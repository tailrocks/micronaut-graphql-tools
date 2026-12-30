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
package example.replaced;

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQL;
import graphql.GraphQLError;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import graphql.schema.GraphQLSchema;
import graphql.schema.StaticDataFetcher;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.SchemaParser;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Primary;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

@Factory
public class ReplacedBeansFactory {

    public static final String SCHEMA = "replaced-schema";
    public static final String INVOCATION = "replaced-invocation";
    public static final String ENGINE = "replaced-engine";
    public static final String PRIMARY_ENGINE = "replaced-primary-engine";
    public static final String RESULT = "replaced-result";

    /** How many times the mutation of the application's engine ran. */
    public static final AtomicInteger MUTATIONS = new AtomicInteger();

    /** How many documents the application's own document provider was asked for. */
    public static final AtomicInteger PROVIDED = new AtomicInteger();

    @Requires(env = SCHEMA)
    // tag::schema[]
    @Bean
    @Singleton
    GraphQLSchema applicationSchema() {
        return new SchemaGenerator().makeExecutableSchema(
                new SchemaParser().parse("schema { query: Query } type Query { owner: String }"),
                RuntimeWiring.newRuntimeWiring()
                        .type("Query", type -> type.dataFetcher("owner", new StaticDataFetcher("application schema")))
                        .build());
    }
    // end::schema[]

    @Requires(env = INVOCATION)
    // tag::invocation[]
    @Bean
    @Singleton
    GraphQLInvocation applicationInvocation() {
        return (data, request, response) -> Mono.just(ExecutionResultImpl.newExecutionResult()
                .data(Map.of("owner", "application invocation"))
                .build());
    }
    // end::invocation[]

    @Requires(env = RESULT)
    @Bean
    @Singleton
    Instrumentation applicationResult() {
        return new SimplePerformantInstrumentation() {
            @Override
            public CompletableFuture<ExecutionResult> instrumentExecutionResult(ExecutionResult result,
                    InstrumentationExecutionParameters parameters, InstrumentationState state) {
                return CompletableFuture.completedFuture(new ExecutionResultImpl(Map.of("owner", "application instrumentation"), List.of()) {
                    @Override
                    public List<GraphQLError> getErrors() {
                        return null;
                    }
                });
            }
        };
    }

    @Requires(env = {ENGINE, PRIMARY_ENGINE})
    @Bean
    @Singleton
    GraphQLSchema applicationEngineSchema() {
        return new SchemaGenerator().makeExecutableSchema(
                new SchemaParser().parse("schema { query: Query mutation: Mutation } type Query { owner: String } type Mutation { rename: String }"),
                RuntimeWiring.newRuntimeWiring()
                        .type("Query", type -> type.dataFetcher("owner", new StaticDataFetcher("application engine")))
                        .type("Mutation", type -> type.dataFetcher("rename", environment -> "renamed " + MUTATIONS.incrementAndGet()))
                        .build());
    }

    @Requires(env = ENGINE)
    @Bean
    @Singleton
    GraphQL applicationEngine(GraphQLSchema schema) {
        return GraphQL.newGraphQL(schema).build();
    }

    @Requires(env = PRIMARY_ENGINE)
    @Bean
    @Primary
    @Singleton
    GraphQL primaryApplicationEngine(GraphQLSchema schema) {
        return GraphQL.newGraphQL(schema).preparsedDocumentProvider(new PreparsedDocumentProvider() {
            // graphql-java 21 declares this one abstract (and calls it from the default getDocumentAsync); later lines
            // removed it, so it carries no @Override to compile on every leg
            public PreparsedDocumentEntry getDocument(ExecutionInput executionInput,
                                                      Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
                PROVIDED.incrementAndGet();
                return parseAndValidate.apply(executionInput);
            }

            @Override
            public CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput executionInput,
                                                                              Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
                PROVIDED.incrementAndGet();
                return CompletableFuture.completedFuture(parseAndValidate.apply(executionInput));
            }
        }).build();
    }

}
