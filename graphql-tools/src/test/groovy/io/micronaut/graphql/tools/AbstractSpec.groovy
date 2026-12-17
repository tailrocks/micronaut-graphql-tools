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
package io.micronaut.graphql.tools

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.ApplicationContext
import io.micronaut.core.annotation.NonNull
import io.micronaut.core.annotation.Nullable
import io.micronaut.http.HttpRequest
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono
import spock.lang.Specification

import java.time.Duration

abstract class AbstractSpec extends Specification {

    /** The upper bound of {@link #invoke}, so that a hung invocation fails the feature instead of the build. */
    protected static final Duration INVOKE_TIMEOUT = Duration.ofSeconds(10)

    /** The smallest schema, a query with one field: the fixture of a spec whose subject is not the schema. */
    @Language("GraphQL")
    protected static final String HELLO_SCHEMA = """
schema {
  query: Query
}

type Query {
  hello: String
}
"""

    protected ApplicationContext applicationContext

    protected void startContext(@Nullable String graphQlSchema, @Nullable String specName = null, Map additionalConfig = [:]) {
        Map defaults = lazyBinding() ? ["micronaut.graphql.tools.eager-init": false] : [:]
        def ctxBuilder = ApplicationContext
                .builder(
                        ["spec.name": specName ?: getClass().simpleName,
                         "micronaut.graphql.tools.manifest.enabled": true] << defaults << additionalConfig,
                        "test"
                )

        if (graphQlSchema != null) {
            TypeDefinitionRegistry typeRegistry = new TypeDefinitionRegistry()
            typeRegistry.merge(new SchemaParser().parse(graphQlSchema))
            ctxBuilder.singletons(typeRegistry)
        }

        applicationContext = ctxBuilder.start()
    }

    /**
     * micronaut-graphql 5 replaces a created GraphQL bean with a transformed copy that has its own default property fetcher, so a
     * bean is no longer the instance that a factory returned. The copy keeps the types of the schema, so an engine, like a schema, is
     * the same one when its query type is.
     */
    protected static boolean sameEngine(GraphQL actual, GraphQL expected) {
        return actual.is(expected) || sameSchema(actual.graphQLSchema, expected.graphQLSchema)
    }

    protected static boolean sameSchema(GraphQLSchema actual, GraphQLSchema expected) {
        return actual.is(expected) || actual.queryType.is(expected.queryType)
    }

    protected boolean lazyBinding() {
        true
    }

    GraphQL getGraphQLBean() {
        applicationContext.getBean(GraphQL.class)
    }

    ExecutionResult executeQuery(@NonNull String query) {
        getGraphQLBean().execute(query.trim())
    }

    /** Runs the operation through the {@link GraphQLInvocation} bean of the context, the way a transport does, and waits at most {@link #INVOKE_TIMEOUT}. */
    protected ExecutionResult invoke(@NonNull String query, Map variables = [:], @Nullable String operationName = null,
                                     @Nullable HttpRequest request = null) {
        invokeAsync(query, variables, operationName, request).block(INVOKE_TIMEOUT)
    }

    /** The same invocation, left unsubscribed for a feature that cancels, times out or collects the result on its own. */
    protected Mono<ExecutionResult> invokeAsync(@NonNull String query, Map variables = [:], @Nullable String operationName = null,
                                                @Nullable HttpRequest request = null) {
        Mono.from(applicationContext.getBean(GraphQLInvocation)
                .invoke(new GraphQLInvocationData(query, operationName, variables), request, null))
    }

    void cleanup() {
        applicationContext?.close()
    }

}
