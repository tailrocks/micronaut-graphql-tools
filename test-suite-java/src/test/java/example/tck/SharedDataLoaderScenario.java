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
package example.tck;

import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.dataloader.DataLoader;
import org.dataloader.MappedBatchLoader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The fixtures of the TCK scenario {@code shared-data-loader}: three batch loaders whose cache the executions share (see the
 * {@code config.properties} of the scenario), counters of their batch calls and of the lookups of the shared cache, and switches
 * that make the batch function of one of them wait for a release, or fail.
 */
public final class SharedDataLoaderScenario {

    static final String SCENARIO = "shared-data-loader";

    private SharedDataLoaderScenario() {
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class Probe implements GraphQLSharedLoaderListener {

        final AtomicInteger batches = new AtomicInteger();
        final AtomicInteger ttlBatches = new AtomicInteger();
        final AtomicInteger partBatches = new AtomicInteger();
        final List<String> partSeen = Collections.synchronizedList(new ArrayList<>());
        final List<String> seen = Collections.synchronizedList(new ArrayList<>());
        final AtomicBoolean hold = new AtomicBoolean();
        final AtomicBoolean failNext = new AtomicBoolean();
        final ConcurrentLinkedQueue<Held> held = new ConcurrentLinkedQueue<>();
        final AtomicInteger hits = new AtomicInteger();
        final AtomicInteger coalesced = new AtomicInteger();
        final AtomicInteger misses = new AtomicInteger();

        @Override
        public void lookup(String loader, int hitCount, int coalescedCount, int missCount) {
            if ("sharedValueLoader".equals(loader)) {
                hits.addAndGet(hitCount);
                coalesced.addAndGet(coalescedCount);
                misses.addAndGet(missCount);
            }
        }
    }

    record Held(CompletableFuture<Map<String, String>> future, Set<String> keys) {
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class SharedValueLoader implements MappedBatchLoader<String, String> {

        private final Probe probe;

        public SharedValueLoader(Probe probe) {
            this.probe = probe;
        }

        @Override
        public CompletionStage<Map<String, String>> load(Set<String> keys) {
            probe.batches.incrementAndGet();
            probe.seen.addAll(keys);
            if (probe.failNext.getAndSet(false)) {
                return CompletableFuture.failedFuture(new IllegalStateException("the batch function failed"));
            }
            if (probe.hold.get()) {
                CompletableFuture<Map<String, String>> future = new CompletableFuture<>();
                probe.held.add(new Held(future, keys));
                return future;
            }
            return CompletableFuture.completedFuture(values(keys));
        }
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class SharedTtlValueLoader implements MappedBatchLoader<String, String> {

        private final Probe probe;

        public SharedTtlValueLoader(Probe probe) {
            this.probe = probe;
        }

        @Override
        public CompletionStage<Map<String, String>> load(Set<String> keys) {
            probe.ttlBatches.incrementAndGet();
            return CompletableFuture.completedFuture(values(keys));
        }
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class SharedPartLoader implements MappedBatchLoader<String, String> {

        private final Probe probe;

        public SharedPartLoader(Probe probe) {
            this.probe = probe;
        }

        @Override
        public CompletionStage<Map<String, String>> load(Set<String> keys) {
            probe.partBatches.incrementAndGet();
            probe.partSeen.addAll(keys);
            return CompletableFuture.completedFuture(values(keys));
        }
    }

    /** Names the partition from the operation variable {@code p}; a real application derives it from the authenticated principal. */
    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class VariablePartitioner implements GraphQLSharedCachePartitioner {

        @Override
        public Object partition(GraphQLExecutionRequest request) {
            return request.getExecutionInput().getVariables().get("p");
        }
    }

    static Map<String, String> values(Set<String> keys) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : keys) {
            values.put(key, "v:" + key);
        }
        return values;
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class Queries {

        private final Probe probe;

        public Queries(Probe probe) {
            this.probe = probe;
        }

        public CompletionStage<List<String>> sharedGet(List<String> keys, @Named("sharedValueLoader") DataLoader<String, String> loader) {
            return loader.loadMany(keys);
        }

        public CompletionStage<List<String>> sharedTtlGet(List<String> keys, @Named("sharedTtlValueLoader") DataLoader<String, String> loader) {
            return loader.loadMany(keys);
        }

        public int sharedBatches() {
            return probe.batches.get();
        }

        public int sharedTtlBatches() {
            return probe.ttlBatches.get();
        }

        public List<String> sharedSeen() {
            synchronized (probe.seen) {
                return new ArrayList<>(probe.seen);
            }
        }

        public int sharedPending() {
            return probe.held.size();
        }

        public boolean sharedHold(boolean on) {
            probe.hold.set(on);
            return on;
        }

        public boolean sharedFailNext() {
            probe.failNext.set(true);
            return true;
        }

        public int sharedRelease(boolean fail) {
            int released = 0;
            Held next;
            while ((next = probe.held.poll()) != null) {
                if (fail) {
                    next.future().completeExceptionally(new IllegalStateException("the batch function failed"));
                } else {
                    next.future().complete(values(next.keys()));
                }
                released++;
            }
            return released;
        }

        public CompletionStage<List<String>> sharedPartGet(String partition, List<String> keys,
                                                           @Named("sharedPartLoader") DataLoader<String, String> loader) {
            return loader.loadMany(keys);
        }

        public int sharedPartBatches() {
            return probe.partBatches.get();
        }

        public List<String> sharedPartSeen() {
            synchronized (probe.partSeen) {
                return new ArrayList<>(probe.partSeen);
            }
        }

        public int sharedHits() {
            return probe.hits.get();
        }

        public int sharedCoalesced() {
            return probe.coalesced.get();
        }

        public int sharedMisses() {
            return probe.misses.get();
        }
    }
}
