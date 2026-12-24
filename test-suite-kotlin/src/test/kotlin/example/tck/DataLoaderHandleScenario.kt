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

import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.execution.DataLoaderKey
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

// The fixtures of the TCK scenario `data-loader-handle`: a resolver reads a loader through the typed handle of its bean and
// by its name, and a lookup of a name that no loader has fails at the call.

@Singleton
@Requires(property = "tck.scenario", value = "data-loader-handle")
class HandleLoader : BatchLoader<String, String> {
    override fun load(keys: List<String>): CompletionStage<List<String>> =
        CompletableFuture.completedFuture(keys.map { "handled:$it:${keys.size}" })
}

// turns on an opt-in dispatch strategy of graphql-java 25 and later, which reports each load of a wrapped loader
@Singleton
@Requires(property = "tck.scenario", value = "data-loader-handle")
class StrategyContributor : GraphQLContextContributor {

    override fun contribute(context: GraphQLContext, request: GraphQLExecutionRequest) {
        context.put("__GJ_enable_data_loader_chaining", true)
    }
}

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "data-loader-handle")
class HandleQueries {

    // tag::handle[]
    fun handleLoaded(environment: DataFetchingEnvironment): CompletionStage<String> {
        // the key and value types come from HandleLoader, and a misspelled class does not compile
        val loader: DataLoader<String, String> = DataLoaderKey.ofBatch(HandleLoader::class.java).get(environment)
        return loader.load("a")
    }
    // end::handle[]

    fun nameLoaded(environment: DataFetchingEnvironment): CompletionStage<String> =
        environment.getDataLoader<String, String>("handleLoader")!!.load("a")

    fun parameterLoaded(loader: DataLoader<String, String>): CompletionStage<String> = loader.load("a")

    fun unknownNameMessage(environment: DataFetchingEnvironment): String =
        try {
            environment.getDataLoader<String, String>("handleLoaders")
            "no error"
        } catch (e: IllegalArgumentException) {
            e.message!!.let { if (it.contains(" handleLoader")) it.substringBefore(" The loaders") + " It lists handleLoader." else it }
        }
}
