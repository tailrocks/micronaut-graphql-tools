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

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimpleInstrumentationContext
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import graphql.execution.instrumentation.parameters.InstrumentationValidationParameters
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.execution.preparsed.PreparsedDocumentProvider
import graphql.language.Document
import graphql.parser.ParserOptions
import graphql.parser.ParsingListener
import graphql.validation.ValidationError
import io.micronaut.context.annotation.Requires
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

/** {@code protection.max-tokens}, a limit on the size of a document, in tokens. */
class DocumentTokenLimitSpec extends AbstractSpec {

    static final String SPEC_NAME = 'DocumentTokenLimitSpec'

    static final String LIMIT = 'micronaut.graphql.tools.protection.max-tokens'

    static final AtomicInteger RESOLVED = new AtomicInteger()

    static final AtomicInteger VALIDATED = new AtomicInteger()

    static final List<String> PARSED = [].asSynchronized()

    static final List<ParserOptions> USED = [].asSynchronized()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  ping: String
}
"""

    void setup() {
        RESOLVED.set(0)
        VALIDATED.set(0)
        PARSED.clear()
        USED.clear()
    }

    // the two braces and one token for each field
    private static String document(int tokens) {
        '{ ' + 'ping ' * (tokens - 2) + '}'
    }

    private static void assertRefused(ExecutionResult result, int limit) {
        assert result.getData() == null
        assert result.errors*.message == ["maximum number of tokens in a document exceeded, the limit is $limit".toString()]
        assert result.errors*.errorType*.toString() == ['ExecutionAborted']
    }

    @Unroll
    void "with a limit of 10, a document of #tokens tokens is #outcome"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 10])

        when:
        def result = executeQuery(document(tokens))

        then:
        if (outcome == 'run') {
            assert result.errors.isEmpty()
            assert result.data == [ping: 'pong']
        } else {
            assertRefused(result, 10)
            assert RESOLVED.get() == 0
        }

        where:
        tokens || outcome
        3      || 'run'
        10     || 'run'
        11     || 'refused'
        400    || 'refused'
    }

    void "the answer does not repeat the document, and commas and comments are not counted"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 3])

        when:
        def served = executeQuery('# a comment with several words\n{ ,,, ping ,,, }')
        def refused = executeQuery('{ aliasOfTheClient: ping }')

        then:
        served.errors.isEmpty()
        assertRefused(refused, 3)
        !refused.toSpecification().toString().contains('aliasOfTheClient')
    }

    void "the value 0 sets no limit"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 0])

        expect:
        executeQuery(document(6000)).errors.isEmpty()
    }

    void "with no value the limit is 5000"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [:])

        when:
        def atLimit = executeQuery(document(5000))
        def over = executeQuery(document(5001))

        then:
        atLimit.errors.isEmpty()
        assertRefused(over, 5000)
    }

    void "a value above the limit of graphql-java leaves that limit in force"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 100_000])

        when:
        def result = executeQuery(document(ParserOptions.defaultOperationParserOptions.maxTokens + 100))

        then:
        result.getData() == null
        result.errors*.errorType*.toString() == ['InvalidSyntax']
    }

    @Unroll
    void "the parser options that the application sets for a request win, with a limit of #own"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 10])
        def options = ParserOptions.defaultOperationParserOptions.transform { it.maxTokens(own) }

        when:
        def result = getGraphQLBean().execute(ExecutionInput.newExecutionInput()
                .query(document(tokens))
                .graphQLContext([(ParserOptions): options])
                .build())

        then:
        result.errors*.errorType*.toString() == errors

        where:
        own | tokens || errors
        50  | 20     || []
        5   | 8      || ['InvalidSyntax']
    }

    void "the reading keeps the listener and the options that the application made the defaults"() {
        given: 'defaults of the JVM, which the features of a specification run one after another, restored below'
        def previous = ParserOptions.defaultOperationParserOptions
        def seen = [].asSynchronized()
        ParsingListener listener = { seen << it.text }
        ParserOptions.setDefaultOperationParserOptions(previous.transform {
            it.readerTrackData(false).maxWhitespaceTokens(1234).maxTokens(8).parsingListener(listener)
        })
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 100, 'spec.options': true])

        when:
        def served = executeQuery(document(4))
        def stricter = executeQuery(document(9))

        then:
        served.errors.isEmpty()
        seen.containsAll(['{', 'ping', '}'])
        !USED.first().readerTrackData
        USED.first().maxWhitespaceTokens == 1234
        stricter.errors*.errorType*.toString() == ['InvalidSyntax']

        cleanup:
        ParserOptions.setDefaultOperationParserOptions(previous)
    }

    void "a negative value stops the start and names the setting"() {
        when:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): -1])
        executeQuery('{ ping }')

        then:
        def failure = thrown(Exception)
        failure.message.contains('protection.max-tokens')
    }

    void "a refused document is not cached and leaves the cached documents where they are"() {
        given: 'a cache of one document'
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 3, 'micronaut.graphql.tools.protection.document-cache-size': 1, 'spec.counting': true])
        executeQuery(document(3))

        when:
        def first = executeQuery(document(4))
        def second = executeQuery(document(4))
        def cached = executeQuery(document(3))

        then:
        assertRefused(first, 3)
        assertRefused(second, 3)
        cached.errors.isEmpty()
        VALIDATED.get() == 1
    }

    void "the instrumentation of the application sees the end of reading a refused document"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 3, 'spec.parsing': true])

        when:
        executeQuery(document(4))

        then:
        PARSED == ['maximum number of tokens in a document exceeded, the limit is 3']
    }

    void "a provider of the application that parses on another thread gets the same answer"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 3, 'spec.provider': true])

        when:
        def refused = executeQuery(document(4))
        def served = executeQuery(document(3))

        then:
        assertRefused(refused, 3)
        served.errors.isEmpty()
    }

    void "a stored document that a decorator passes on is checked too"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 3, 'spec.stored': true])

        when:
        def result = executeQuery('{ ping }')

        then:
        assertRefused(result, 3)
        RESOLVED.get() == 0
    }

    void "the limit is checked next to the limit on fragment definitions"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(LIMIT): 20, 'micronaut.graphql.tools.protection.max-fragments': 1])

        when:
        def fragments = executeQuery('{ ping } fragment A on Query { ping } fragment B on Query { ping }')
        def tokens = executeQuery(document(21))

        then:
        fragments.errors*.message == ['maximum number of fragment definitions exceeded 2 > 1']
        assertRefused(tokens, 20)
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'DocumentTokenLimitSpec')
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
    @Requires(property = 'spec.name', value = 'DocumentTokenLimitSpec')
    @Requires(property = 'spec.options')
    static class Options extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<List<ValidationError>> beginValidation(InstrumentationValidationParameters parameters,
                                                                      InstrumentationState state) {
            USED.add(parameters.executionInput.graphQLContext.get(ParserOptions))
            super.beginValidation(parameters, state)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'DocumentTokenLimitSpec')
    @Requires(property = 'spec.parsing')
    static class Parsing extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<Document> beginParse(InstrumentationExecutionParameters parameters, InstrumentationState state) {
            SimpleInstrumentationContext.whenCompleted { document, failure -> PARSED.add(failure?.message) }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'DocumentTokenLimitSpec')
    @Requires(property = 'spec.provider')
    static class OwnProvider implements GraphQLBuilderCustomizer {
        @Override
        void customize(graphql.GraphQL.Builder builder) {
            builder.preparsedDocumentProvider(new Elsewhere())
        }
    }

    static class Elsewhere implements PreparsedDocumentProvider {
        @Override
        CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput input,
                                                                   Function<ExecutionInput, PreparsedDocumentEntry> parse) {
            CompletableFuture.supplyAsync { parse.apply(input) }
        }

        // abstract on the oldest graphql-java line
        PreparsedDocumentEntry getDocument(ExecutionInput input, Function<ExecutionInput, PreparsedDocumentEntry> parse) {
            getDocumentAsync(input, parse).join()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'DocumentTokenLimitSpec')
    @Requires(property = 'spec.stored')
    static class Stored implements GraphQLDocumentProviderDecorator {
        @Override
        CompletableFuture<PreparsedDocumentEntry> getDocument(ExecutionInput input,
                Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next) {
            next.apply(input.transform { it.query(document(4)) })
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'DocumentTokenLimitSpec')
    @GraphQLRootResolver
    static class Query {
        String ping() {
            RESOLVED.incrementAndGet()
            'pong'
        }
    }
}
