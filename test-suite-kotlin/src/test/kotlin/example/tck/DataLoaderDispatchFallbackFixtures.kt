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

import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

// The fixtures of the TCK scenario `data-loader-dispatch-fallback`: a loader, and a field whose second load is queued by the
// continuation of the first, after graphql-java dispatched its level.

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "data-loader-dispatch-fallback")
class DataLoaderDispatchFallbackQueries {

    fun dispatchFallbackChained(loader: DataLoader<String, String>): CompletionStage<String> =
        loader.load("a").thenCompose { loader.load(it) }
}

@Singleton
@Requires(property = "tck.scenario", value = "data-loader-dispatch-fallback")
class DispatchFallbackLoader : BatchLoader<String, String> {

    override fun load(keys: List<String>): CompletionStage<List<String>> =
        CompletableFuture.completedFuture(keys.map { "$it+" })
}
