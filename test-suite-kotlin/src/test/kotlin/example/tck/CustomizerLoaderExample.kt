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
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.context.annotation.Requires
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoaderFactory
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

// The example of the DataLoader page: a customizer registers a loader in the registry of the input it receives.

@Requires(property = "docs.example", value = "customizer-loader")
// tag::customizer-loader[]
@Singleton
class BookCustomizer : GraphQLExecutionInputCustomizer {

    override fun customize(
        input: ExecutionInput, httpRequest: HttpRequest<*>?, httpResponse: MutableHttpResponse<String>?
    ): Publisher<ExecutionInput> {
        input.dataLoaderRegistry.register("editionLoader", DataLoaderFactory.newDataLoader(EditionBatch()))
        return Mono.just(input)
    }
}

class EditionBatch : BatchLoader<Long, String> {
    override fun load(keys: List<Long>): CompletionStage<List<String>> =
        CompletableFuture.completedFuture(keys.map { "edition-$it" })
}
// end::customizer-loader[]
