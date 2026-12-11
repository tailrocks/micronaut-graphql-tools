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
package example.tck

import graphql.ExecutionInput
import graphql.schema.DataFetchingEnvironment
import groovy.transform.CompileStatic
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicInteger

// The fixtures of the TCK scenario `customizer-loader`: a customizer registers a loader in the registry of its input, and one
// execution batches it beside a loader of the library. With `replace: true` the customizer returns a registry of its own
// instead, and the library's loader is unavailable.

@CompileStatic
class CustomizerLoaderScenario {

    @Singleton
    @Requires(property = 'tck.scenario', value = 'customizer-loader')
    static class Counters {
        final AtomicInteger libraryBatches = new AtomicInteger()
        final AtomicInteger customizerBatches = new AtomicInteger()
    }

    // The library's loader: a batch loader bean.
    @Singleton
    @Requires(property = 'tck.scenario', value = 'customizer-loader')
    static class BookLoader implements BatchLoader<String, String> {
        private final Counters counters

        BookLoader(Counters counters) {
            this.counters = counters
        }

        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            counters.libraryBatches.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { 'book-' + it })
        }
    }

    @Singleton
    @Requires(property = 'tck.scenario', value = 'customizer-loader')
    static class LoaderCustomizer implements GraphQLExecutionInputCustomizer {
        private final Counters counters

        LoaderCustomizer(Counters counters) {
            this.counters = counters
        }

        @Override
        Publisher<ExecutionInput> customize(ExecutionInput input, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            if (input.variables['replace'] == Boolean.TRUE) {
                return Mono.just(input.transform { it.dataLoaderRegistry(new DataLoaderRegistry()) })
            }
            input.dataLoaderRegistry.register('customizerLoader', DataLoaderFactory.newDataLoader(new EditionBatch(counters)))
            Mono.just(input)
        }
    }

    static class EditionBatch implements BatchLoader<String, String> {
        private final Counters counters

        EditionBatch(Counters counters) {
            this.counters = counters
        }

        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            counters.customizerBatches.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { 'edition-' + it })
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'tck.scenario', value = 'customizer-loader')
    static class Queries {
        private final Counters counters

        Queries(Counters counters) {
            this.counters = counters
        }

        CompletionStage<String> customizerLoaderBoth(DataLoader<String, String> bookLoader, DataFetchingEnvironment environment) {
            DataLoader<String, String> editionLoader = environment.getDataLoader('customizerLoader')
            bookLoader.load('a').thenCombine(editionLoader.load('a')) { String book, String edition -> book + '|' + edition }
        }

        String customizerLoaderCounts() {
            'library:' + counters.libraryBatches.get() + ',customizer:' + counters.customizerBatches.get()
        }

        CompletionStage<String> customizerLoaderReplaced(DataLoader<String, String> bookLoader) {
            bookLoader.load('a')
        }
    }
}
