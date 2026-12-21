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
import jakarta.inject.Singleton;
import org.dataloader.BatchLoader;
import org.dataloader.DataLoader;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * The fixtures of the TCK scenario {@code data-loader-dispatch-fallback}: a loader, and a field whose second load is queued
 * by the continuation of the first, after graphql-java dispatched its level.
 */
public final class DataLoaderDispatchFallbackScenario {

    private DataLoaderDispatchFallbackScenario() {
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "data-loader-dispatch-fallback")
    public static class Queries {

        public CompletionStage<String> dispatchFallbackChained(DataLoader<String, String> loader) {
            return loader.load("a").thenCompose(loader::load);
        }
    }

    @Singleton
    @Requires(property = "tck.scenario", value = "data-loader-dispatch-fallback")
    public static class DispatchFallbackLoader implements BatchLoader<String, String> {

        @Override
        public CompletionStage<List<String>> load(List<String> keys) {
            return CompletableFuture.completedFuture(keys.stream().map(key -> key + "+").toList());
        }
    }
}
