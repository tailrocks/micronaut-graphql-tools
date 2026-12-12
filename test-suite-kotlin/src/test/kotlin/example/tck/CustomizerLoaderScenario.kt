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

class CustomizerLoaderScenario {

    @Singleton
    @Requires(property = "tck.scenario", value = "customizer-loader")
    class Counters {
        val libraryBatches = AtomicInteger()
        val customizerBatches = AtomicInteger()
    }

    // The library's loader: a batch loader bean.
    @Singleton
    @Requires(property = "tck.scenario", value = "customizer-loader")
    class BookLoader(private val counters: Counters) : BatchLoader<String, String> {
        override fun load(keys: List<String>): CompletionStage<List<String>> {
            counters.libraryBatches.incrementAndGet()
            return CompletableFuture.completedFuture(keys.map { "book-$it" })
        }
    }

    @Singleton
    @Requires(property = "tck.scenario", value = "customizer-loader")
    class LoaderCustomizer(private val counters: Counters) : GraphQLExecutionInputCustomizer {
        override fun customize(input: ExecutionInput, request: HttpRequest<*>?, response: MutableHttpResponse<String>?): Publisher<ExecutionInput> {
            if (input.variables["replace"] == true) {
                return Mono.just(input.transform { it.dataLoaderRegistry(DataLoaderRegistry()) })
            }
            input.dataLoaderRegistry.register("customizerLoader", DataLoaderFactory.newDataLoader(EditionBatch(counters)))
            return Mono.just(input)
        }
    }

    class EditionBatch(private val counters: Counters) : BatchLoader<String, String> {
        override fun load(keys: List<String>): CompletionStage<List<String>> {
            counters.customizerBatches.incrementAndGet()
            return CompletableFuture.completedFuture(keys.map { "edition-$it" })
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = "tck.scenario", value = "customizer-loader")
    class Queries(private val counters: Counters) {

        fun customizerLoaderBoth(bookLoader: DataLoader<String, String>, environment: DataFetchingEnvironment): CompletionStage<String> {
            val editionLoader = environment.getDataLoader<String, String>("customizerLoader")!!
            return bookLoader.load("a").thenCombine(editionLoader.load("a")) { book, edition -> "$book|$edition" }
        }

        fun customizerLoaderCounts(): String =
            "library:${counters.libraryBatches.get()},customizer:${counters.customizerBatches.get()}"

        fun customizerLoaderReplaced(bookLoader: DataLoader<String, String>): CompletionStage<String> = bookLoader.load("a")
    }
}
