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
import org.dataloader.Try;
import org.dataloader.ValueCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * The cache that the executions of an application share for one batch loader, when the values live in a {@code ValueCache} of the
 * application. The library keeps the loads in progress, and the application owns everything else: the size, the expiry, the
 * place of the values and their invalidation by other means. The store calls only {@code getValues}, {@code setValues},
 * {@code delete} and {@code clear} of the cache, which are the same in every java-dataloader line that the library supports.
 *
 * <p>For each key of a batch call the store answers in one of three ways. <em>Joined</em>: another call has the key in flight, so this
 * call waits for it. <em>Owned</em>: nobody has the key, so this call puts it in flight, asks the cache, and loads the keys that
 * the cache does not have. A key that the cache has is a <em>hit</em>. A failure of the cache, a {@code ValueCachingNotSupported},
 * a failed or {@code null} entry of a lookup and a lookup that answers a wrong number of keys are all a miss, so a cache outage
 * never fails a load. One lock guards the map of loads in progress. It is held only for map operations, never while the cache or the
 * batch function runs or while a future completes.</p>
 *
 * <p>When the batch function returns, the store issues {@code setValues} and does not wait for it, and then completes the callers and
 * the joiners of the load. The issue comes first because a continuation of a caller may invalidate, and an invalidation waits for the
 * pending sets. The entry stays in flight until {@code setValues} has completed, so that there is no moment at which a key is neither
 * in flight nor in the cache: a call in between joins the finished entry. Only a value is stored. A failure, a missing key and a
 * {@code null} value complete the entry and are forgotten, and are never passed to the cache. A failure of {@code setValues} is logged
 * and does not fail the load.</p>
 *
 * <p>Invalidation drops the entry in flight, so that a load that started before it stores nothing, deletes the key in the cache and
 * waits. It also waits for every {@code setValues} of the key that has not completed, whoever dropped it: such a set may land after the
 * delete, so once it has completed the store deletes the key again, and the invalidation waits for that delete too. When an
 * invalidation returns, no value that was loaded before it is in the cache or on its way there.</p>
 *
 * @param <K> the key type, with a stable {@code equals} and {@code hashCode}
 * @param <V> the value type
 */
@Internal
public final class ValueCacheSharedLoaderStore<K, V> implements SharedLoaderStore<K, V> {

    private static final Logger LOG = LoggerFactory.getLogger(ValueCacheSharedLoaderStore.class);

    private final String name;
    private final ValueCache<K, V> cache;
    private final List<GraphQLSharedLoaderListener> listeners;
    private final ReentrantLock lock = new ReentrantLock();
    private final Map<K, InFlight<V>> inFlight = new HashMap<>();
    /** The entries whose {@code setValues} has not settled yet, by key, in the order they started; guarded by the lock. */
    private final Map<K, List<InFlight<V>>> pendingSets = new HashMap<>();
    private final AtomicBoolean setFailureLogged = new AtomicBoolean();
    private final AtomicBoolean lookupFailureLogged = new AtomicBoolean();

    public ValueCacheSharedLoaderStore(String name, ValueCache<K, V> cache, List<GraphQLSharedLoaderListener> listeners) {
        this.name = name;
        this.cache = cache;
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
        lock.lock();
        try {
            for (K key : distinct) {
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
        if (owned.isEmpty()) {
            notifyLookup(0, joined.size(), 0);
        } else {
            waits.add(lookUpAndLoad(owned, joined.size(), loader, found));
        }
        CompletableFuture.allOf(waits.toArray(new CompletableFuture<?>[0])).whenComplete((ignored, failure) -> {
            if (failure != null) {
                result.completeExceptionally(SharedLoaderStore.unwrap(failure));
            } else {
                // every write to found happened before the future that this runs on completed, so no monitor is needed
                result.complete(found);
            }
        });
        return result;
    }

    /** Asks the cache for the owned keys, then loads the ones it does not have. Every owned entry ends completed. */
    private CompletableFuture<Void> lookUpAndLoad(Map<K, InFlight<V>> owned, int joins, Function<List<K>, CompletionStage<Map<K, V>>> loader,
                                                  Map<K, V> found) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        List<K> ownedKeys = new ArrayList<>(owned.keySet());
        CompletionStage<List<Try<V>>> lookup;
        try {
            lookup = cache.getValues(List.copyOf(ownedKeys));
            if (lookup == null) {
                lookup = CompletableFuture.failedFuture(new IllegalStateException("getValues returned null"));
            }
        } catch (Throwable thrown) {
            lookup = CompletableFuture.failedFuture(thrown);
        }
        lookup.whenComplete((tries, failure) -> {
            try {
                answered(owned, ownedKeys, joins, tries, failure, loader, found, done);
            } catch (Throwable thrown) {
                abandon(owned, thrown);
                done.completeExceptionally(thrown);
            }
        });
        return done;
    }

    private void answered(Map<K, InFlight<V>> owned, List<K> ownedKeys, int joins, @Nullable List<Try<V>> tries, @Nullable Throwable failure,
                          Function<List<K>, CompletionStage<Map<K, V>>> loader, Map<K, V> found, CompletableFuture<Void> done) {
        boolean usable = failure == null && tries != null && tries.size() == ownedKeys.size();
        if (!usable) {
            lookupFailed(failure, tries == null ? null : tries.size(), ownedKeys.size());
        }
        Map<K, V> hits = new LinkedHashMap<>();
        Map<K, InFlight<V>> missing = new LinkedHashMap<>();
        for (int i = 0; i < ownedKeys.size(); i++) {
            K key = ownedKeys.get(i);
            Try<V> attempt = usable ? tries.get(i) : null;
            V value = attempt != null && attempt.isSuccess() ? attempt.get() : null;
            if (value != null) {
                hits.put(key, value);
            } else {
                missing.put(key, owned.get(key));
            }
        }
        notifyLookup(hits.size(), joins, missing.size());
        lock.lock();
        try {
            for (K key : hits.keySet()) {
                inFlight.remove(key, owned.get(key));
            }
        } finally {
            lock.unlock();
        }
        for (Map.Entry<K, V> hit : hits.entrySet()) {
            owned.get(hit.getKey()).future.complete(hit.getValue());
        }
        synchronized (found) {
            found.putAll(hits);
        }
        if (missing.isEmpty()) {
            done.complete(null);
            return;
        }
        CompletionStage<Map<K, V>> stage;
        try {
            stage = loader.apply(new ArrayList<>(missing.keySet()));
            if (stage == null) {
                throw new IllegalStateException("The batch function of the shared loader '" + name + "' returned null instead of a CompletionStage");
            }
        } catch (Throwable thrown) {
            abandon(missing, thrown);
            done.completeExceptionally(thrown);
            return;
        }
        stage.whenComplete((loaded, loadFailure) -> loaded(missing, loaded, loadFailure, found, done));
    }

    private void lookupFailed(@Nullable Throwable failure, @Nullable Integer answered, int asked) {
        String what = failure != null ? SharedLoaderStore.unwrap(failure).toString()
                : answered == null ? "it answered no list" : "it answered " + answered + " entries for " + asked + " keys";
        if (lookupFailureLogged.compareAndSet(false, true)) {
            LOG.warn("The ValueCache of the shared loader '{}' did not answer a lookup, which counts as a miss, so the keys are loaded; "
                    + "the loads are not affected. Later failures of this cache are logged at DEBUG: {}", name, what);
        } else {
            LOG.debug("The ValueCache of the shared loader '{}' did not answer a lookup, which counts as a miss: {}", name, what, failure);
        }
    }

    /** Completes the entries of a finished batch function, and then stores the values that are still current. */
    private void loaded(Map<K, InFlight<V>> missing, @Nullable Map<K, V> loaded, @Nullable Throwable loadFailure, Map<K, V> found,
                        CompletableFuture<Void> done) {
        Throwable error = loadFailure;
        if (error == null && loaded == null) {
            error = new IllegalStateException("The batch function of the shared loader '" + name + "' completed with null instead of a result");
        }
        // the map belongs to the application: read it once, outside the lock, so that a map that throws strands no entry
        Map<K, V> values = new HashMap<>();
        if (error == null) {
            try {
                for (K key : missing.keySet()) {
                    values.put(key, loaded.get(key));
                }
            } catch (Throwable thrown) {
                // an Error of the map too: it would escape into a completion callback and leave the callers waiting
                error = thrown;
            }
        }
        Throwable cause = error == null ? null : SharedLoaderStore.unwrap(error);
        List<K> setKeys = new ArrayList<>();
        List<V> setValues = new ArrayList<>();
        List<InFlight<V>> setting = new ArrayList<>();
        lock.lock();
        try {
            for (Map.Entry<K, InFlight<V>> own : missing.entrySet()) {
                K key = own.getKey();
                if (inFlight.get(key) != own.getValue()) {
                    // invalidated while loading: nothing is stored, the waiting calls still get the value
                    continue;
                }
                V value = cause == null ? values.get(key) : null;
                if (!SharedLoaderStore.cacheable(value)) {
                    inFlight.remove(key);
                } else {
                    // the entry stays in flight until the cache has the value, and counts as a pending set until then
                    pendingSets.computeIfAbsent(key, k -> new ArrayList<>(1)).add(own.getValue());
                    setKeys.add(key);
                    setValues.add(value);
                    setting.add(own.getValue());
                }
            }
        } finally {
            lock.unlock();
        }
        for (int i = 0; i < setKeys.size(); i++) {
            K key = setKeys.get(i);
            InFlight<V> entry = setting.get(i);
            entry.settled.whenComplete((ignored, failure) -> forgetPending(key, entry));
        }
        try {
            // the store is issued before anything completes: a continuation of a caller may invalidate, and an invalidation waits for
            // the pending sets, so the set must already be on its way when the first continuation runs
            if (!setKeys.isEmpty()) {
                store(setKeys, setValues, setting);
            }
        } finally {
            for (Map.Entry<K, InFlight<V>> own : missing.entrySet()) {
                if (cause != null) {
                    own.getValue().future.completeExceptionally(cause);
                } else {
                    own.getValue().future.complete(values.get(own.getKey()));
                }
            }
            if (cause != null) {
                done.completeExceptionally(cause);
            } else {
                synchronized (found) {
                    for (K key : missing.keySet()) {
                        found.put(key, values.get(key));
                    }
                }
                done.complete(null);
            }
        }
    }

    private void forgetPending(K key, InFlight<V> entry) {
        lock.lock();
        try {
            List<InFlight<V>> pending = pendingSets.get(key);
            if (pending != null) {
                pending.remove(entry);
                if (pending.isEmpty()) {
                    pendingSets.remove(key);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    private void store(List<K> keys, List<V> values, List<InFlight<V>> entries) {
        CompletionStage<?> set;
        try {
            set = cache.setValues(List.copyOf(keys), List.copyOf(values));
            if (set == null) {
                set = CompletableFuture.completedFuture(null);
            }
        } catch (Throwable thrown) {
            set = CompletableFuture.failedFuture(thrown);
        }
        set.whenComplete((ignored, failure) -> {
            if (failure != null) {
                setFailed(failure);
            }
            settle(keys, entries);
        });
    }

    private void setFailed(Throwable failure) {
        if (setFailureLogged.compareAndSet(false, true)) {
            LOG.warn("The ValueCache of the shared loader '{}' failed to store loaded values, so they are not cached; the loads are not "
                    + "affected. Later failures of this cache are logged at DEBUG: {}", name, SharedLoaderStore.unwrap(failure).toString());
        } else {
            LOG.debug("The ValueCache of the shared loader '{}' failed to store loaded values", name, failure);
        }
    }

    /** Ends the in-flight state of the entries whose values were stored, and deletes again the keys that were dropped meanwhile. */
    private void settle(List<K> keys, List<InFlight<V>> entries) {
        boolean[] dropped = new boolean[keys.size()];
        lock.lock();
        try {
            for (int i = 0; i < keys.size(); i++) {
                dropped[i] = !inFlight.remove(keys.get(i), entries.get(i));
            }
        } finally {
            lock.unlock();
        }
        for (int i = 0; i < keys.size(); i++) {
            InFlight<V> entry = entries.get(i);
            if (dropped[i]) {
                // the key was invalidated while the set was in flight, and the set may have landed after the delete
                delete(keys.get(i), false).whenComplete((ignored, failure) -> entry.settle(failure));
            } else {
                entry.settle(null);
            }
        }
    }

    /** Completes every entry that is still current with the failure and forgets it: nothing reached the cache for them. */
    private void abandon(Map<K, InFlight<V>> entries, Throwable failure) {
        lock.lock();
        try {
            for (Map.Entry<K, InFlight<V>> entry : entries.entrySet()) {
                inFlight.remove(entry.getKey(), entry.getValue());
            }
        } finally {
            lock.unlock();
        }
        for (InFlight<V> entry : entries.values()) {
            entry.future.completeExceptionally(failure);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void invalidateKeys(Set<?> loaderKeys, Function<? super K, ?> loaderKeyOf) {
        List<InFlight<V>> settling = new ArrayList<>();
        List<CompletableFuture<Void>> pending = new ArrayList<>(loaderKeys.size() * 2);
        lock.lock();
        try {
            for (Object key : loaderKeys) {
                inFlight.remove((K) key);
                // every set that has not settled, not only the ones that this call dropped: an earlier invalidation may have dropped
                // one, and this call must not return while that value can still land
                List<InFlight<V>> sets = pendingSets.get((K) key);
                if (sets != null) {
                    settling.addAll(sets);
                }
            }
        } finally {
            lock.unlock();
        }
        for (Object key : loaderKeys) {
            pending.add(delete((K) key, true));
        }
        for (InFlight<V> entry : settling) {
            pending.add(entry.settled);
        }
        try {
            await(pending, loaderKeys.size() + " key(s)");
        } finally {
            // a load that began after the first drop may have looked the key up before the delete landed, and holds a stale value:
            // it must not be joinable by a call that starts after this one returns
            lock.lock();
            try {
                for (Object key : loaderKeys) {
                    inFlight.remove((K) key);
                }
            } finally {
                lock.unlock();
            }
        }
    }

    @Override
    public void invalidateAll() {
        List<InFlight<V>> settling = new ArrayList<>();
        lock.lock();
        try {
            for (List<InFlight<V>> sets : pendingSets.values()) {
                settling.addAll(sets);
            }
            inFlight.clear();
        } finally {
            lock.unlock();
        }
        List<CompletableFuture<Void>> pending = new ArrayList<>(settling.size() + 1);
        pending.add(clear());
        for (InFlight<V> entry : settling) {
            pending.add(entry.settled);
        }
        try {
            await(pending, "every key");
        } finally {
            // see invalidateKeys: loads that began between the first drop and the end of the clear may hold a value that the clear missed
            lock.lock();
            try {
                inFlight.clear();
            } finally {
                lock.unlock();
            }
        }
    }

    /** @return the number of loads in progress, including the values that are on their way to the cache */
    public int inFlightSize() {
        lock.lock();
        try {
            return inFlight.size();
        } finally {
            lock.unlock();
        }
    }

    /**
     * @param applicationKey whether the key comes from the application's invalidation call, which may name a key of another type than the
     *                       loader's: such a key cannot be in the cache. A key that the store itself holds has the loader's type, so a
     *                       {@code ClassCastException} from the cache for it is a failure of the cache.
     */
    private CompletableFuture<Void> delete(K key, boolean applicationKey) {
        try {
            CompletableFuture<Void> deleted = cache.delete(key);
            return deleted == null ? CompletableFuture.completedFuture(null) : deleted;
        } catch (ClassCastException wrongKeyType) {
            return applicationKey ? CompletableFuture.completedFuture(null) : CompletableFuture.failedFuture(wrongKeyType);
        } catch (Throwable thrown) {
            return CompletableFuture.failedFuture(thrown);
        }
    }

    private CompletableFuture<Void> clear() {
        try {
            CompletableFuture<Void> cleared = cache.clear();
            return cleared == null ? CompletableFuture.completedFuture(null) : cleared;
        } catch (Throwable thrown) {
            return CompletableFuture.failedFuture(thrown);
        }
    }

    /** Waits for every future, and then fails with the first failure: the calls that dropped keys must know that a key may still be cached. */
    private void await(List<CompletableFuture<Void>> pending, String what) {
        try {
            CompletableFuture.allOf(pending.toArray(new CompletableFuture<?>[0])).join();
        } catch (CompletionException e) {
            throw new IllegalStateException("The ValueCache of the shared loader '" + name + "' failed to drop " + what
                    + ", so the cache may still hold stale values: " + SharedLoaderStore.unwrap(e), SharedLoaderStore.unwrap(e));
        }
    }

    private void notifyLookup(int hits, int coalesced, int misses) {
        for (GraphQLSharedLoaderListener listener : listeners) {
            try {
                listener.lookup(name, hits, coalesced, misses);
            } catch (RuntimeException ignored) {
                // a listener never fails a load
            }
        }
    }

    private static final class InFlight<V> {
        final CompletableFuture<V> future = new CompletableFuture<>();
        /** Completes when the cache has stored the value of this entry, and the key was deleted again if it was dropped meanwhile. */
        final CompletableFuture<Void> settled = new CompletableFuture<>();

        void settle(@Nullable Throwable failure) {
            if (failure == null) {
                settled.complete(null);
            } else {
                settled.completeExceptionally(failure);
            }
        }
    }

}
