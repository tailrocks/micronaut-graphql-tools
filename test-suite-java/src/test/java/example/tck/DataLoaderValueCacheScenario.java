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
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import jakarta.inject.Singleton;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderOptions;
import org.dataloader.MappedBatchLoader;
import org.dataloader.ValueCache;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * The fixtures of the TCK scenario {@code data-loader-value-cache}: an application cache, a {@code ValueCache} bean, that a
 * customizer gives to one loader, so that the executions share its values, and a counter that shows how often the loader ran.
 */
public final class DataLoaderValueCacheScenario {

    private DataLoaderValueCacheScenario() {
    }

    @Singleton
    @Requires(property = "tck.scenario", value = "data-loader-value-cache")
    public static class SkuLoader implements MappedBatchLoader<String, String> {

        final AtomicInteger batches = new AtomicInteger();

        @Override
        public CompletionStage<Map<String, String>> load(Set<String> skus) {
            batches.incrementAndGet();
            return CompletableFuture.completedFuture(skus.stream().collect(Collectors.toMap(sku -> sku, sku -> "title of " + sku)));
        }
    }

    @Requires(property = "tck.scenario", value = "data-loader-value-cache")
    // tag::value-cache[]
    @Singleton
    public static class SkuValueCache implements ValueCache<String, String> {

        // an application cache needs a bound and an expiry, for example Caffeine; this map only grows
        private final Map<String, String> values = new ConcurrentHashMap<>();

        @Override
        public CompletableFuture<String> get(String key) {
            String value = values.get(key);
            // a failed future is a miss
            return value == null ? CompletableFuture.failedFuture(new NoSuchElementException(key)) : CompletableFuture.completedFuture(value);
        }

        @Override
        public CompletableFuture<String> set(String key, String value) {
            values.put(key, value);
            return CompletableFuture.completedFuture(value);
        }

        @Override
        public CompletableFuture<Void> delete(String key) {
            values.remove(key);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public CompletableFuture<Void> clear() {
            values.clear();
            return CompletableFuture.completedFuture(null);
        }
    }

    // end::value-cache[]

    @Requires(property = "tck.scenario", value = "data-loader-value-cache")
    // tag::customizer[]
    @Singleton
    public static class SkuLoaderOptions implements GraphQLDataLoaderOptionsCustomizer {

        private final SkuValueCache cache;

        SkuLoaderOptions(SkuValueCache cache) {
            this.cache = cache;
        }

        @Override
        public String getLoaderName() {
            return "skuLoader";
        }

        @Override
        public DataLoaderOptions customize(DataLoaderOptions options) {
            if (!options.cachingEnabled()) {
                // a subscription event has no cache by design: keep that
                return options;
            }
            // valueCache() exists in java-dataloader 3.x and 6.x, so one body serves both
            return new DataLoaderOptions() {
                @Override
                public Optional<ValueCache<?, ?>> valueCache() {
                    return Optional.of(cache);
                }
            };
        }
    }
    // end::customizer[]

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "data-loader-value-cache")
    public static class Queries {

        private final SkuLoader skuLoader;

        public Queries(SkuLoader skuLoader) {
            this.skuLoader = skuLoader;
        }

        public CompletionStage<String> skuTitle(String sku, DataLoader<String, String> loader) {
            return loader.load(sku);
        }

        public int skuBatches() {
            return skuLoader.batches.get();
        }
    }
}
