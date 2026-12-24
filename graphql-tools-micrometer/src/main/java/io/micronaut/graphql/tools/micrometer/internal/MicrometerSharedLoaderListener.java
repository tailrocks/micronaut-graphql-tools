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
package io.micronaut.graphql.tools.micrometer.internal;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micronaut.configuration.metrics.annotation.RequiresMetrics;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics;
import jakarta.inject.Singleton;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts the lookups in, and the evictions from, the caches that executions share for a batch loader. The counters of a loader
 * are registered on the first report of a loader's cache; later reports read a map and increment. It runs next to the listener
 * beans of the application, which the library calls as well.
 */
@Internal
@Singleton
@RequiresMetrics
@Requires(classes = {MeterRegistry.class, GraphQLSharedLoaderListener.class})
@Requires(property = GraphQLMetricsConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
@Requires(property = MicrometerSharedLoaderListener.ENABLED, notEquals = StringUtils.FALSE)
final class MicrometerSharedLoaderListener implements GraphQLSharedLoaderListener {

    /** The key that turns the meters of the shared cache off. */
    static final String ENABLED = GraphQLMetricsConfiguration.PREFIX + ".shared-cache.enabled";

    private final MeterRegistry registry;
    private final ConcurrentHashMap<String, Counters> loaders = new ConcurrentHashMap<>();

    MicrometerSharedLoaderListener(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void lookup(String loader, int hits, int coalesced, int misses) {
        Counters counters = counters(loader);
        increment(counters.hit, hits);
        increment(counters.join, coalesced);
        increment(counters.miss, misses);
    }

    @Override
    public void evicted(String loader, int count) {
        increment(counters(loader).size, count);
    }

    @Override
    public void expired(String loader, int count) {
        increment(counters(loader).expired, count);
    }

    private static void increment(Counter counter, int count) {
        if (count > 0) {
            counter.increment(count);
        }
    }

    private Counters counters(String loader) {
        Counters counters = loaders.get(loader);
        return counters != null ? counters : loaders.computeIfAbsent(loader, this::register);
    }

    private Counters register(String loader) {
        return new Counters(
                lookups(loader, GraphQLMetrics.RESULT_HIT), lookups(loader, GraphQLMetrics.RESULT_JOIN), lookups(loader, GraphQLMetrics.RESULT_MISS),
                evictions(loader, GraphQLMetrics.CAUSE_SIZE), evictions(loader, GraphQLMetrics.CAUSE_EXPIRED));
    }

    private Counter lookups(String loader, String result) {
        return Counter.builder(GraphQLMetrics.DATA_LOADER_CACHE_LOOKUPS)
                .tag(GraphQLMetrics.LOADER_TAG, loader).tag(GraphQLMetrics.RESULT_TAG, result).register(registry);
    }

    private Counter evictions(String loader, String cause) {
        return Counter.builder(GraphQLMetrics.DATA_LOADER_CACHE_EVICTIONS)
                .tag(GraphQLMetrics.LOADER_TAG, loader).tag(GraphQLMetrics.CAUSE_TAG, cause).register(registry);
    }

    private record Counters(Counter hit, Counter join, Counter miss, Counter size, Counter expired) {
    }

}
