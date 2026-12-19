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
package io.micronaut.graphql.tools.customizer

import graphql.ExecutionInput
import graphql.GraphQL
import graphql.GraphqlErrorBuilder
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.execution.preparsed.PreparsedDocumentProvider
import graphql.language.Document
import graphql.language.Field
import graphql.language.OperationDefinition
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Order
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.protection.GetMutationGuard
import io.micronaut.graphql.tools.internal.protection.MutationOverGetException
import io.micronaut.http.HttpRequest
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Function

/** {@link GraphQLDocumentProviderDecorator} links run in front of the library's document cache and keep it. */
class GraphQLDocumentProviderDecoratorSpec extends AbstractSpec {

    static final String SPEC_NAME = 'GraphQLDocumentProviderDecoratorSpec'

    /** What the links did, in order. */
    static final List<String> EVENTS = Collections.synchronizedList([])
    /** Counts the parses that the execution runs: the cache hits do not parse. */
    static final AtomicInteger PARSES = new AtomicInteger()
    static final AtomicInteger SECRET_RESOLVED = new AtomicInteger()
    static final AtomicInteger MUTATED = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
}

type Query {
  hello: String
  secret: String
}

type Mutation {
  bump: String
}
"""

    void setup() {
        EVENTS.clear()
        PARSES.set(0)
        SECRET_RESOLVED.set(0)
        MUTATED.set(0)
    }

    void "a decorator keeps the document cache: the same text is parsed once and the decorator runs every time"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'counting'])

        when:
        def first = executeQuery('{ hello }')
        def second = executeQuery('{ hello }')

        then:
        first.data == [hello: 'world']
        second.data == [hello: 'world']
        EVENTS == ['counting', 'counting']
        PARSES.get() == 1
        applicationContext.getBean(GraphQL).preparsedDocumentProvider instanceof GetMutationGuard
    }

    void "a decorator that returns an entry with an error rejects the operation, cached or not, and no resolver runs"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'rejecting'])

        when:
        def first = executeQuery('{ secret }')
        def second = executeQuery('{ secret }')
        def allowed = executeQuery('{ hello }')

        then:
        first.errors*.message == ['secret is not allowed']
        second.errors*.message == ['secret is not allowed']
        first.getData() == null
        SECRET_RESOLVED.get() == 0
        PARSES.get() == 2

        and: 'the other operation is served'
        allowed.errors.isEmpty()
        allowed.data == [hello: 'world']
    }

    void "decorators run lowest order first and each one wraps the following one"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'ordered'])

        when:
        def result = executeQuery('{ hello }')

        then:
        result.data == [hello: 'world']
        EVENTS == ['>order-10', '>order-20', '>order-30', '<order-30', '<order-20', '<order-10']
    }

    void "with the cache switched off a decorator reaches a lookup that parses every time"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'counting', 'micronaut.graphql.tools.protection.document-cache-size': 0])

        when:
        def results = (1..3).collect { executeQuery('{ hello }') }

        then:
        results.every { it.data == [hello: 'world'] }
        EVENTS == ['counting', 'counting', 'counting']
        PARSES.get() == 3
    }

    void "a decorator can resolve the query text that is looked up, and the cache is keyed by the resolved text"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'persisted'])

        when:
        def results = (1..3).collect { executeQuery('persisted:hello') }

        then:
        results.every { it.errors.isEmpty() && it.data == [hello: 'world'] }
        PARSES.get() == 1
    }

    void "a builder customizer that sets a provider still replaces the cache and the decorators"() {
        given: 'a decorator and a customizer that sets its own provider'
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'customizer'])

        when:
        def results = (1..2).collect { executeQuery('{ hello }') }

        then:
        results.every { it.data == [hello: 'world'] }
        EVENTS == ['customizer', 'customizer']
        PARSES.get() == 2
        applicationContext.getBean(GraphQL).preparsedDocumentProvider instanceof GetMutationGuard
    }

    void "a mutation over GET is still refused with a decorator present, and over POST it runs"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['spec.scenario': 'counting'])

        when:
        invoke('mutation { bump }', [:], null, HttpRequest.GET('/graphql'))

        then:
        def e = thrown(Exception)
        rootCause(e) instanceof MutationOverGetException
        MUTATED.get() == 0

        when:
        def result = invoke('mutation { bump }', [:], null, HttpRequest.POST('/graphql', [:]))

        then:
        result.errors.isEmpty()
        MUTATED.get() == 1
        EVENTS == ['counting', 'counting']
    }

    private static Throwable rootCause(Throwable t) {
        while (t.cause != null && !t.is(t.cause)) {
            t = t.cause
        }
        t
    }

    /** The provider of a builder customizer: records its own use and parses every time. */
    static class CustomizerProvider implements PreparsedDocumentProvider {
        // graphql-java 21 declares getDocument as the abstract method and 25 declares getDocumentAsync; implementing both fits both
        PreparsedDocumentEntry getDocument(ExecutionInput executionInput,
                                           Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidateFunction) {
            EVENTS << 'customizer'
            return parseAndValidateFunction.apply(executionInput)
        }

        CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput executionInput,
                                                                   Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidateFunction) {
            return CompletableFuture.completedFuture(getDocument(executionInput, parseAndValidateFunction))
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class ParseCounter extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<Document> beginParse(InstrumentationExecutionParameters parameters, InstrumentationState state) {
            PARSES.incrementAndGet()
            super.beginParse(parameters, state)
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class DecoratorFactory {
        @Bean
        @Singleton
        @Requires(property = 'spec.scenario', value = 'counting')
        GraphQLDocumentProviderDecorator counting() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                EVENTS << 'counting'
                next.apply(input)
            } as GraphQLDocumentProviderDecorator
        }

        @Bean
        @Singleton
        @Requires(property = 'spec.scenario', value = 'rejecting')
        GraphQLDocumentProviderDecorator rejecting() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                next.apply(input).thenApply { PreparsedDocumentEntry entry ->
                    selectsSecret(entry) ? new PreparsedDocumentEntry(GraphqlErrorBuilder.newError().message('secret is not allowed').build()) : entry
                }
            } as GraphQLDocumentProviderDecorator
        }

        @Bean
        @Singleton
        @Requires(property = 'spec.scenario', value = 'persisted')
        GraphQLDocumentProviderDecorator persisted() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                // the text of a persisted query is looked up by its name; the library's cache is keyed by the resolved text
                input.query.startsWith('persisted:') ? next.apply(input.transform { it.query('{ ' + input.query.substring(10) + ' }') }) : next.apply(input)
            } as GraphQLDocumentProviderDecorator
        }

        // declared out of order on purpose: the order comes from @Order
        @Bean
        @Singleton
        @Order(30)
        @Requires(property = 'spec.scenario', value = 'ordered')
        GraphQLDocumentProviderDecorator third() {
            return ordered('order-30')
        }

        @Bean
        @Singleton
        @Order(10)
        @Requires(property = 'spec.scenario', value = 'ordered')
        GraphQLDocumentProviderDecorator first() {
            return ordered('order-10')
        }

        @Bean
        @Singleton
        @Order(20)
        @Requires(property = 'spec.scenario', value = 'ordered')
        GraphQLDocumentProviderDecorator second() {
            return ordered('order-20')
        }

        @Bean
        @Singleton
        @Requires(property = 'spec.scenario', value = 'customizer')
        GraphQLDocumentProviderDecorator ignored() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                EVENTS << 'decorator'
                next.apply(input)
            } as GraphQLDocumentProviderDecorator
        }

        @Bean
        @Singleton
        @Requires(property = 'spec.scenario', value = 'customizer')
        GraphQLBuilderCustomizer replacingProvider() {
            return { GraphQL.Builder builder ->
                builder.preparsedDocumentProvider(new CustomizerProvider())
            } as GraphQLBuilderCustomizer
        }

        private static boolean selectsSecret(PreparsedDocumentEntry entry) {
            def operation = entry.document?.definitions?.find { it instanceof OperationDefinition } as OperationDefinition
            operation?.selectionSet?.selections?.any { it instanceof Field && ((Field) it).name == 'secret' }
        }

        private static GraphQLDocumentProviderDecorator ordered(String name) {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                EVENTS << ('>' + name)
                next.apply(input).thenApply { PreparsedDocumentEntry entry ->
                    EVENTS << ('<' + name)
                    entry
                }
            } as GraphQLDocumentProviderDecorator
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Resolver {
        String hello() {
            return 'world'
        }

        String secret() {
            SECRET_RESOLVED.incrementAndGet()
            return 'classified'
        }

        String bump() {
            MUTATED.incrementAndGet()
            return 'bumped'
        }
    }

}
