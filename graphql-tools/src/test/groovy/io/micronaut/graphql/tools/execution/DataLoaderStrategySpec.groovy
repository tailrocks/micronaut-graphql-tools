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
package io.micronaut.graphql.tools.execution

import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.intellij.lang.annotations.Language

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/**
 * The opt-in dispatch strategies of graphql-java 25 and later, and the ways a resolver gets its loader, also with the
 * dispatch fallback on. A graphql-java release without the strategies ignores their keys.
 */
class DataLoaderStrategySpec extends AbstractSpec {

    static final String SPEC_NAME = 'DataLoaderStrategySpec'
    static volatile String strategyKey

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  byParameter: String
  byHandle: String
  byName: String
  chainedByParameter: String
  chainedByHandle: String
  chainedByName: String
}
"""

    void 'a load through #way is dispatched with #strategy on'() {
        given:
        strategyKey = strategy
        startContext(SCHEMA, SPEC_NAME)

        when:
        def result = invoke("{ $way }")

        then:
        result.errors.isEmpty()
        result.data == [(way): 'v-a']

        where:
        [way, strategy] << [['byParameter', 'byHandle', 'byName'],
                            ['__GJ_enable_data_loader_chaining', '__GJ_enable_data_loader_exhausted_dispatching']].combinations()
    }

    void 'a load that a continuation queues through #way is dispatched with the dispatch fallback on (#strategy)'() {
        given:
        strategyKey = strategy
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.data-loader-dispatch-fallback': '50ms',
                                         'micronaut.graphql.tools.execution.timeout': '10s'])

        when:
        def result = invoke("{ $way }")

        then:
        result.errors.isEmpty()
        result.data == [(way): 'v-v-a']

        where:
        [way, strategy] << [['chainedByParameter', 'chainedByHandle', 'chainedByName'],
                            ['no strategy', '__GJ_enable_data_loader_chaining', '__GJ_enable_data_loader_exhausted_dispatching']].combinations()
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class ValueLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys.collect { 'v-' + it })
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class StrategyContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            context.put(strategyKey, true)
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<String> byParameter(DataLoader<String, String> valueLoader) {
            valueLoader.load('a')
        }

        CompletionStage<String> byHandle(DataFetchingEnvironment environment) {
            DataLoaderKey.ofBatch(ValueLoader).get(environment).load('a')
        }

        CompletionStage<String> byName(DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('valueLoader').load('a')
        }

        CompletionStage<String> chainedByParameter(DataLoader<String, String> valueLoader) {
            valueLoader.load('a').thenCompose { String first -> valueLoader.load(first) }
        }

        CompletionStage<String> chainedByHandle(DataFetchingEnvironment environment) {
            def loader = DataLoaderKey.ofBatch(ValueLoader).get(environment)
            loader.load('a').thenCompose { String first -> loader.load(first) }
        }

        CompletionStage<String> chainedByName(DataFetchingEnvironment environment) {
            def loader = environment.<DataLoader<String, String>> getDataLoader('valueLoader')
            loader.load('a').thenCompose { String first -> loader.load(first) }
        }
    }
}
