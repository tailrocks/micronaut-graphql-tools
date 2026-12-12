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

import graphql.ExecutionInput;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import jakarta.inject.Singleton;
import org.dataloader.BatchLoader;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderRegistry;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The fixtures of the TCK scenario {@code customizer-loader}: a customizer registers a loader in the registry of its input,
 * and one execution batches it beside a loader of the library. With {@code replace: true} the customizer returns a registry
 * of its own instead, and the library's loader is unavailable.
 */
public final class CustomizerLoaderScenario {

    static final String SCENARIO = "customizer-loader";

    private CustomizerLoaderScenario() {
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class Counters {

        final AtomicInteger libraryBatches = new AtomicInteger();
        final AtomicInteger customizerBatches = new AtomicInteger();
    }

    /** The library's loader: a batch loader bean. */
    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class BookLoader implements BatchLoader<String, String> {

        private final Counters counters;

        public BookLoader(Counters counters) {
            this.counters = counters;
        }

        @Override
        public CompletionStage<List<String>> load(List<String> keys) {
            counters.libraryBatches.incrementAndGet();
            return CompletableFuture.completedFuture(keys.stream().map(key -> "book-" + key).toList());
        }
    }

    @Singleton
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class LoaderCustomizer implements GraphQLExecutionInputCustomizer {

        private final Counters counters;

        public LoaderCustomizer(Counters counters) {
            this.counters = counters;
        }

        @Override
        public Publisher<ExecutionInput> customize(ExecutionInput input, HttpRequest request, MutableHttpResponse<String> response) {
            if (Boolean.TRUE.equals(input.getVariables().get("replace"))) {
                return Mono.just(input.transform(builder -> builder.dataLoaderRegistry(new DataLoaderRegistry())));
            }
            input.getDataLoaderRegistry().register("customizerLoader", DataLoaderFactory.<String, String>newDataLoader(
                    keys -> {
                        counters.customizerBatches.incrementAndGet();
                        return CompletableFuture.completedFuture(keys.stream().map(key -> "edition-" + key).toList());
                    }));
            return Mono.just(input);
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = SCENARIO)
    public static class Queries {

        private final Counters counters;

        public Queries(Counters counters) {
            this.counters = counters;
        }

        public CompletionStage<String> customizerLoaderBoth(DataLoader<String, String> bookLoader, DataFetchingEnvironment environment) {
            DataLoader<String, String> editionLoader = environment.getDataLoader("customizerLoader");
            return bookLoader.load("a").thenCombine(editionLoader.load("a"), (book, edition) -> book + "|" + edition);
        }

        public String customizerLoaderCounts() {
            return "library:" + counters.libraryBatches.get() + ",customizer:" + counters.customizerBatches.get();
        }

        public CompletionStage<String> customizerLoaderReplaced(DataLoader<String, String> bookLoader) {
            return bookLoader.load("a");
        }
    }
}
