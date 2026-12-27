/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.internal.execution.shared;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * The cache that the executions of an application share for one batch loader, kept in memory by the library with a size bound
 * and an optional time to live. It sits behind the batch function of the
 * per-execution {@code DataLoader}, so each execution keeps its own batching and its own cache, and only the keys that
 * the shared cache cannot answer reach the batch function.
 *
 * <p>For each key of a batch call the store answers in one of three ways: a <em>hit</em> (a completed value is cached), a
 * <em>join</em> (another call is loading the key now, so this call waits for that load) or <em>owned</em> (nobody has the key, so
 * this call installs an in-flight entry and loads it). Completed values live in a least-recently-used map of at most
 * {@code maxSize} entries, with the time to live counted from the completion of the load. In-flight entries are in a separate map,
 * so they never count against the size and never evict a value; there is at most one for each key being loaded, so
 * that map is bounded by the batches in progress. One lock guards both maps. It is held only for map operations, never
 * while the batch function runs or while a future completes.</p>
 *
 * <p>Only a value is cached. A failure, a missing key and a {@code null} value complete the entry (the waiting calls get the
 * failure, or {@code null}) and are then forgotten, so the next call loads again. Every path that owns an entry ends by
 * completing it, so a joiner never waits for an entry that nobody will complete.</p>
 *
 * @param <K> the key type, with a stable {@code equals} and {@code hashCode}
 * @param <V> the value type, shared by reference between executions
 */
@Internal
public final class LruSharedLoaderStore<K, V> implements SharedLoaderStore<K, V> {

    private final String name;
    private final int maxSize;
    private final long ttlNanos;
    private final LongSupplier clock;
    private final List<GraphQLSharedLoaderListener> listeners;
    private final ReentrantLock lock = new ReentrantLock();
    private final LinkedHashMap<K, Cached<V>> values = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<K, InFlight<V>> inFlight = new HashMap<>();

    public LruSharedLoaderStore(String name, int maxSize, @Nullable Duration timeToLive, LongSupplier clock, List<GraphQLSharedLoaderListener> listeners) {
        if (maxSize <= 0) {
            throw new IllegalArgumentException("maxSize must be positive: " + maxSize);
        }
        this.name = name;
        this.maxSize = maxSize;
        this.ttlNanos = timeToLive == null ? 0 : timeToLive.toNanos();
        this.clock = clock;
        this.listeners = listeners;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public CompletionStage<Map<K, V>> resolve(List<K> keys, Function<List<K>, CompletionStage<Map<K, V>>> loader) {
        Set<K> distinct = new LinkedHashSet<>(keys);
        Map<K, V> found = new HashMap<>();
        Map<K, InFlight<V>> joined = new LinkedHashMap<>();
        Map<K, InFlight<V>> owned = new LinkedHashMap<>();
        int expired = 0;
        lock.lock();
        try {
            long now = clock.getAsLong();
            for (K key : distinct) {
                Cached<V> cached = values.get(key);
                if (cached != null && cached.expired(now)) {
                    values.remove(key);
                    expired++;
                    cached = null;
                }
                if (cached != null) {
                    found.put(key, cached.value);
                    continue;
                }
                InFlight<V> flying = inFlight.get(key);
                if (flying != null) {
                    joined.put(key, flying);
                } else {
                    InFlight<V> entry = new InFlight<>();
                    inFlight.put(key, entry);
                    owned.put(key, entry);
                }
            }
        } finally {
            lock.unlock();
        }
        notifyLookup(found.size(), joined.size(), owned.size(), expired);

        CompletableFuture<Map<K, V>> result = new CompletableFuture<>();
        if (owned.isEmpty() && joined.isEmpty()) {
            result.complete(found);
            return result;
        }
        List<CompletableFuture<Void>> waits = new ArrayList<>(joined.size() + 1);
        // a joiner waits on a copy of the entry, so that a cancel of the copy never reaches the entry that others wait on
        for (Map.Entry<K, InFlight<V>> join : joined.entrySet()) {
            K key = join.getKey();
            waits.add(join.getValue().future.thenAccept(value -> {
                synchronized (found) {
                    found.put(key, value);
                }
            }));
        }
        if (!owned.isEmpty()) {
            waits.add(load(owned, loader, found));
        }
        CompletableFuture.allOf(waits.toArray(new CompletableFuture<?>[0])).whenComplete((ignored, failure) -> {
            if (failure != null) {
                result.completeExceptionally(SharedLoaderStore.unwrap(failure));
            } else {
                synchronized (found) {
                    result.complete(found);
                }
            }
        });
        return result;
    }

    private CompletableFuture<Void> load(Map<K, InFlight<V>> owned, Function<List<K>, CompletionStage<Map<K, V>>> loader, Map<K, V> found) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        CompletionStage<Map<K, V>> stage;
        try {
            stage = loader.apply(new ArrayList<>(owned.keySet()));
            if (stage == null) {
                throw new IllegalStateException("The batch function of the shared loader '" + name + "' returned null instead of a CompletionStage");
            }
        } catch (Throwable thrown) {
            finish(owned, null, thrown);
            done.completeExceptionally(thrown);
            return done;
        }
        stage.whenComplete((loaded, failure) -> {
            Throwable error = failure;
            if (error == null && loaded == null) {
                error = new IllegalStateException("The batch function of the shared loader '" + name + "' completed with null instead of a result");
            }
            // the map belongs to the application: read it once, before any entry is touched, so that a map that throws fails the load
            Map<K, V> values = new HashMap<>();
            if (error == null) {
                try {
                    for (K key : owned.keySet()) {
                        values.put(key, loaded.get(key));
                    }
                } catch (Throwable thrown) {
                    // an Error of the map too: it would escape into a completion callback and leave the callers waiting
                    error = thrown;
                }
            }
            Throwable cause = error == null ? null : SharedLoaderStore.unwrap(error);
            finish(owned, cause == null ? values : null, cause);
            if (cause != null) {
                done.completeExceptionally(cause);
                return;
            }
            synchronized (found) {
                found.putAll(values);
            }
            done.complete(null);
        });
        return done;
    }

    /** Completes every owned entry, whatever happened, and stores the values of the entries that are still current. */
    private void finish(Map<K, InFlight<V>> owned, @Nullable Map<K, V> loaded, @Nullable Throwable failure) {
        int evicted = 0;
        try {
            lock.lock();
            try {
                long now = clock.getAsLong();
                for (Map.Entry<K, InFlight<V>> own : owned.entrySet()) {
                    if (inFlight.get(own.getKey()) != own.getValue()) {
                        // invalidated while loading: nothing is stored, the waiting calls still get the value
                        continue;
                    }
                    inFlight.remove(own.getKey());
                    V value = loaded == null ? null : loaded.get(own.getKey());
                    if (failure == null && SharedLoaderStore.cacheable(value)) {
                        values.put(own.getKey(), new Cached<>(value, ttlNanos > 0, now + ttlNanos));
                    }
                }
                Iterator<Map.Entry<K, Cached<V>>> iterator = values.entrySet().iterator();
                while (values.size() > maxSize && iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                    evicted++;
                }
            } finally {
                lock.unlock();
            }
        } finally {
            for (Map.Entry<K, InFlight<V>> own : owned.entrySet()) {
                if (failure != null) {
                    own.getValue().future.completeExceptionally(failure);
                } else {
                    own.getValue().future.complete(loaded == null ? null : loaded.get(own.getKey()));
                }
            }
        }
        if (evicted > 0) {
            for (GraphQLSharedLoaderListener listener : listeners) {
                try {
                    listener.evicted(name, evicted);
                } catch (RuntimeException ignored) {
                    // a listener never fails a load
                }
            }
        }
    }

    private void notifyLookup(int hits, int coalesced, int misses, int expired) {
        for (GraphQLSharedLoaderListener listener : listeners) {
            try {
                listener.lookup(name, hits, coalesced, misses);
                if (expired > 0) {
                    listener.expired(name, expired);
                }
            } catch (RuntimeException ignored) {
                // a listener never fails a load
            }
        }
    }

    @Override
    public void invalidateKeys(Set<?> loaderKeys, Function<? super K, ?> loaderKeyOf) {
        invalidateMatching(stored -> loaderKeys.contains(loaderKeyOf.apply(stored)));
    }

    /**
     * Removes the value of one key, and detaches the load of it that is in progress, so that this load stores nothing. Calls that
     * already wait for that load still get its value.
     *
     * @param key the key
     */
    public void invalidate(K key) {
        lock.lock();
        try {
            values.remove(key);
            inFlight.remove(key);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes the value of every key that the predicate accepts, and detaches the load in progress of each such key, so that
     * that load stores nothing. The predicate runs under the lock of the store: it must be quick and must not call the store.
     *
     * @param matching tells whether a stored key is dropped
     */
    public void invalidateMatching(Predicate<? super K> matching) {
        lock.lock();
        try {
            values.keySet().removeIf(matching);
            inFlight.keySet().removeIf(matching);
        } finally {
            lock.unlock();
        }
    }

    /** Removes every value and detaches every load in progress. */
    @Override
    public void invalidateAll() {
        lock.lock();
        try {
            values.clear();
            inFlight.clear();
        } finally {
            lock.unlock();
        }
    }

    /** @return the number of cached values, without the loads in progress */
    public int size() {
        lock.lock();
        try {
            return values.size();
        } finally {
            lock.unlock();
        }
    }

    /** @return the number of loads in progress */
    public int inFlightSize() {
        lock.lock();
        try {
            return inFlight.size();
        } finally {
            lock.unlock();
        }
    }

    private record Cached<V>(V value, boolean timed, long expiresAt) {

        boolean expired(long now) {
            return timed && now - expiresAt >= 0;
        }
    }

    private static final class InFlight<V> {
        final CompletableFuture<V> future = new CompletableFuture<>();
    }

}
