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
package example.executioninput

import graphql.ExecutionInput
import graphql.execution.ExecutionId
import graphql.schema.DataFetchingEnvironment
import graphql.schema.idl.SchemaParser
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.http.context.ServerRequestContext
import jakarta.inject.Singleton
import reactor.core.scheduler.NonBlocking

import java.util.concurrent.atomic.AtomicInteger

/**
 * An application that sets the locale, the execution id, the root and the local context in a GraphQLExecutionInputContributor
 * (#1790). The values come from the transport, so that a resolver shows what the contributor saw on each of them.
 */
@Factory
class ExecutionInputFixtures {

    static final String ENVIRONMENT = 'execution-input-contributor'

    @Bean
    @Singleton
    @Requires(env = ENVIRONMENT)
    GraphQLTypeDefinitionRegistryCustomizer schema() {
        return { registry ->
            registry.merge(new SchemaParser().parse('''
extend type Query {
  inputLocale: String
  inputExecutionId: String
  inputRoot: String
  inputLocalContext: String
  inputLegacyContext: String
  inputCalls: Int
}
'''))
        } as GraphQLTypeDefinitionRegistryCustomizer
    }
}

@Singleton
@Requires(env = ExecutionInputFixtures.ENVIRONMENT)
class TransportInputContributor implements GraphQLExecutionInputContributor {

    /** How many times the contributor has been called: once for each operation, whatever the transport. */
    final AtomicInteger calls = new AtomicInteger()

    @Override
    ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
        calls.incrementAndGet()
        String correlation = request.httpRequest?.headers?.get('X-Correlation-Id')
        String path = ServerRequestContext.currentRequest().map { it.path }.orElse('none')
        String where = NonBlocking.isInstance(Thread.currentThread()) ? 'event-loop' : 'executor'
        input.transform {
            it.locale(Locale.forLanguageTag('fr-CA'))
                    .executionId(ExecutionId.from(correlation ?: 'missing'))
                    .root('root-' + request.transport)
                    .localContext('local-' + where + '-' + path)
                    .context('legacy')
        }
    }
}

@Singleton
@GraphQLRootResolver
@Requires(env = ExecutionInputFixtures.ENVIRONMENT)
class ExecutionInputQueries {

    private final TransportInputContributor contributor

    ExecutionInputQueries(TransportInputContributor contributor) {
        this.contributor = contributor
    }

    int inputCalls() { contributor.calls.get() }

    String inputLocale(DataFetchingEnvironment environment) { environment.locale.toLanguageTag() }

    String inputExecutionId(DataFetchingEnvironment environment) { environment.executionId.toString() }

    String inputRoot(DataFetchingEnvironment environment) { environment.root }

    String inputLocalContext(DataFetchingEnvironment environment) { environment.localContext }

    String inputLegacyContext(DataFetchingEnvironment environment) { environment.context }
}
