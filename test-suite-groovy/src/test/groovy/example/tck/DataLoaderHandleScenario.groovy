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
import groovy.transform.CompileStatic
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

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'data-loader-handle')
class HandleLoader implements BatchLoader<String, String> {

    @Override
    CompletionStage<List<String>> load(List<String> keys) {
        CompletableFuture.completedFuture(keys.collect { String key -> "handled:${key}:${keys.size()}" as String })
    }
}

// turns on an opt-in dispatch strategy of graphql-java 25 and later, which reports each load of a wrapped loader
@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'data-loader-handle')
class StrategyContributor implements GraphQLContextContributor {

    @Override
    void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
        context.put('__GJ_enable_data_loader_chaining', true)
    }
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'data-loader-handle')
class HandleQueries {

    // tag::handle[]
    CompletionStage<String> handleLoaded(DataFetchingEnvironment environment) {
        // the key and value types come from HandleLoader, and a misspelled class does not compile
        DataLoader<String, String> loader = DataLoaderKey.ofBatch(HandleLoader).get(environment)
        return loader.load('a')
    }
    // end::handle[]

    CompletionStage<String> nameLoaded(DataFetchingEnvironment environment) {
        DataLoader<String, String> loader = environment.getDataLoader('handleLoader')
        return loader.load('a')
    }

    CompletionStage<String> parameterLoaded(DataLoader<String, String> loader) {
        return loader.load('a')
    }

    String unknownNameMessage(DataFetchingEnvironment environment) {
        try {
            environment.getDataLoader('handleLoaders')
        } catch (IllegalArgumentException e) {
            String message = e.message
            return message.contains(' handleLoader') ? message.substring(0, message.indexOf(' The loaders')) + ' It lists handleLoader.' : message
        }
        return 'no error'
    }
}
