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

import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationValidationParameters
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.execution.preparsed.PreparsedDocumentProvider
import graphql.validation.ValidationError
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import spock.lang.Unroll

import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Function

/** {@code protection.max-fragments}, a limit on the number of fragment definitions of a document. */
class FragmentDefinitionLimitSpec extends AbstractSpec {

    static final String SPEC_NAME = 'FragmentDefinitionLimitSpec'

    static final String LIMIT = 'micronaut.graphql.tools.protection.max-fragments'

    static final AtomicInteger RESOLVED = new AtomicInteger()

    static final AtomicInteger VALIDATED = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  ping: String
}
"""

    void setup() {
        RESOLVED.set(0)
        VALIDATED.set(0)
    }

    private static String spreading(int fragments) {
        '{ ' + (0..<fragments).collect { "...F$it" }.join(' ') + ' ping } ' + definitions(fragments)
    }

    private static String definitions(int fragments) {
        (0..<fragments).collect { "fragment F$it on Query { ping }" }.join(' ')
    }

    private static void assertRefused(ExecutionResult result, int fragments, int limit) {
        assert result.getData() == null
        assert result.errors*.message == ["maximum number of fragment definitions exceeded $fragments > $limit".toString()]
        assert result.errors*.errorType*.toString() == ['ExecutionAborted']
    }

    @Unroll
    void "with a limit of 3, a document with #fragments fragment definitions is #outcome"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 3])

        when:
        def result = executeQuery(spreading(fragments))

        then:
        if (outcome == 'run') {
            assert result.errors.isEmpty()
            assert result.data == [ping: 'pong']
        } else {
            assertRefused(result, fragments, 3)
            assert RESOLVED.get() == 0
        }

        where:
        fragments || outcome
        0         || 'run'
        3         || 'run'
        4         || 'refused'
        40        || 'refused'
    }

    void "a fragment that no operation spreads counts, and an inline fragment does not"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 1])

        when:
        def unused = executeQuery('{ ping } ' + definitions(2))
        def inline = executeQuery('{ ... on Query { ping } ... on Query { ping } ...F0 } ' + definitions(1))

        then:
        assertRefused(unused, 2, 1)
        inline.errors.isEmpty()
    }

    @Unroll
    void "without a value the limit is 200, and a document with #fragments fragment definitions is #outcome"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        def result = executeQuery(spreading(fragments))

        then:
        if (outcome == 'run') {
            assert result.errors.isEmpty()
        } else {
            assertRefused(result, fragments, 200)
        }

        where:
        fragments || outcome
        200       || 'run'
        201       || 'refused'
    }

    void "the value 0 sets no limit"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 0])

        expect:
        executeQuery(spreading(201)).errors.isEmpty()
    }

    void "a negative value stops the start and names the setting"() {
        when:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): -1])
        executeQuery('{ ping }')

        then:
        def failure = thrown(Exception)
        failure.message.contains('protection.max-fragments')
    }

    void "a refused document is not cached and leaves the cached documents where they are"() {
        given: 'a cache of one document'
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 1, 'micronaut.graphql.tools.protection.document-cache-size': 1, 'spec.counting': true])
        executeQuery(spreading(1))

        when:
        def first = executeQuery(spreading(2))
        def second = executeQuery(spreading(2))
        def cached = executeQuery(spreading(1))

        then:
        assertRefused(first, 2, 1)
        assertRefused(second, 2, 1)
        cached.errors.isEmpty()
        VALIDATED.get() == 1
    }

    void "a provider of the application that parses on another thread gets the same answer"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 1, 'spec.provider': true])

        when:
        def refused = executeQuery(spreading(2))
        def served = executeQuery(spreading(1))

        then:
        assertRefused(refused, 2, 1)
        served.errors.isEmpty()
    }

    void "a stored document that a decorator passes on is checked too"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 1, 'spec.stored': true])

        when:
        def result = executeQuery('{ ping }')

        then:
        assertRefused(result, 2, 1)
        RESOLVED.get() == 0
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentDefinitionLimitSpec')
    @Requires(property = 'spec.counting')
    static class Counting extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<List<ValidationError>> beginValidation(InstrumentationValidationParameters parameters,
                                                                      InstrumentationState state) {
            VALIDATED.incrementAndGet()
            super.beginValidation(parameters, state)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentDefinitionLimitSpec')
    @Requires(property = 'spec.provider')
    static class OwnProvider implements GraphQLBuilderCustomizer {
        @Override
        void customize(graphql.GraphQL.Builder builder) {
            builder.preparsedDocumentProvider(new Elsewhere())
        }
    }

    static class Elsewhere implements PreparsedDocumentProvider {
        @Override
        CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(graphql.ExecutionInput input,
                                                                   Function<graphql.ExecutionInput, PreparsedDocumentEntry> parse) {
            CompletableFuture.supplyAsync { parse.apply(input) }
        }

        // abstract on the oldest graphql-java line
        PreparsedDocumentEntry getDocument(graphql.ExecutionInput input,
                                           Function<graphql.ExecutionInput, PreparsedDocumentEntry> parse) {
            getDocumentAsync(input, parse).join()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentDefinitionLimitSpec')
    @Requires(property = 'spec.stored')
    static class Stored implements GraphQLDocumentProviderDecorator {
        @Override
        CompletableFuture<PreparsedDocumentEntry> getDocument(graphql.ExecutionInput input,
                Function<graphql.ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next) {
            next.apply(input.transform { it.query(spreading(2)) })
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'FragmentDefinitionLimitSpec')
    @GraphQLRootResolver
    static class Query {
        String ping() {
            RESOLVED.incrementAndGet()
            'pong'
        }
    }
}
