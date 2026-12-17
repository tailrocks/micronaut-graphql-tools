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
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.dataloader.DataLoader;
import org.dataloader.MappedBatchLoader;
import org.dataloader.ValueCache;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * The fixtures of the TCK scenario {@code shared-data-loader-value-cache}: a loader whose shared cache is an application
 * {@code ValueCache} bean named after the loader, so that the executions share the values that the application cache holds.
 */
public final class SharedDataLoaderValueCacheScenario {

    private SharedDataLoaderValueCacheScenario() {
    }

    @Singleton
    @Requires(property = "tck.scenario", value = "shared-data-loader-value-cache")
    public static class LabelLoader implements MappedBatchLoader<String, String> {

        final AtomicInteger batches = new AtomicInteger();

        @Override
        public CompletionStage<Map<String, String>> load(Set<String> codes) {
            batches.incrementAndGet();
            return CompletableFuture.completedFuture(codes.stream().collect(Collectors.toMap(code -> code, code -> "label " + code)));
        }
    }

    @Requires(property = "tck.scenario", value = "shared-data-loader-value-cache")
    // tag::value-cache-store[]
    @Singleton
    @Named("labelLoader")
    public static class LabelValueCache implements ValueCache<String, String> {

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
    // end::value-cache-store[]

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "shared-data-loader-value-cache")
    public static class Queries {

        private final LabelLoader labelLoader;
        private final LabelValueCache cache;

        public Queries(LabelLoader labelLoader, LabelValueCache cache) {
            this.labelLoader = labelLoader;
            this.cache = cache;
        }

        public CompletionStage<String> labelTitle(String code, DataLoader<String, String> loader) {
            return loader.load(code);
        }

        public int labelBatches() {
            return labelLoader.batches.get();
        }

        public boolean labelStored(String code) {
            return !cache.get(code).isCompletedExceptionally();
        }
    }
}
