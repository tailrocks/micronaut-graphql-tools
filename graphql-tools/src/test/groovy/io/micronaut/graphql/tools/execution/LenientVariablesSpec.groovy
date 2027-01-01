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
import graphql.Scalars
import graphql.schema.CoercingParseValueException
import graphql.ExecutionInput
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

import java.util.concurrent.CompletableFuture
import java.util.function.Function

/** {@code execution.lenient-variables}: variables of another JSON type are read as older servers read them. */
class LenientVariablesSpec extends AbstractSpec {

    static final String SPEC = 'LenientVariablesSpec'

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  where(number: Int): String!
  echo(number: Int, price: Float, flag: Boolean, text: String, numbers: [Int!], nested: Nested): String!
}

input Nested {
  number: Int!
  text: String
}
"""

    static final String QUERY = '''query Echo($n: Int, $p: Float, $f: Boolean, $t: String, $l: [Int!], $o: Nested) {
  echo(number: $n, price: $p, flag: $f, text: $t, numbers: $l, nested: $o)
}'''

    private void start(boolean lenient) {
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.lenient-variables': lenient])
    }

    private static boolean graphqlJavaReadsText() {
        try {
            Scalars.GraphQLInt.coercing.parseValue('5', GraphQLContext.getDefault(), Locale.ROOT)
            return true
        } catch (CoercingParseValueException ignored) {
            return false
        }
    }

    void "by default a text is read as graphql-java reads it"() {
        given:
        start(false)

        when:
        def result = invoke(QUERY, [n: '5'])

        then: 'graphql-java decides, and its oldest supported line reads the text itself'
        result.errors.isEmpty() == graphqlJavaReadsText()
    }

    void "a value is read as the declared type says, also in a list and an input object, and again from the cached document"() {
        given:
        start(true)
        Map variables = [n: '5.0', p: '2.5', f: 0, t: 7, l: ['1', 2], o: [number: '1e2', text: true]]

        expect:
        (1..2).collect { invoke(QUERY, variables) }.every {
            it.errors.isEmpty() && it.data == [echo: '5 2.5 false 7 [1, 2] 100 true']
        }
    }

    void "the document that a provider resolved from another text is the one whose variables are read"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.lenient-variables': true, 'spec.stored': true])

        when:
        def result = invoke('stored:echo', [n: '5'])

        then:
        result.errors.isEmpty()
        result.data.echo.startsWith('5 ')
    }

    @Requires(property = 'spec.stored', value = 'true')
    @Factory
    static class StoredQueries {
        @Bean
        @Singleton
        GraphQLDocumentProviderDecorator stored() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                next.apply(input.query == 'stored:echo' ? input.transform { it.query(QUERY) } : input)
            } as GraphQLDocumentProviderDecorator
        }
    }

    void "a number written as a very long text is not parsed"() {
        given:
        start(true)

        when:
        def result = invoke(QUERY, [n: '0' * 200 + '5'])

        then: 'the library leaves it to graphql-java as it was sent'
        result.errors.isEmpty() == graphqlJavaReadsText()
    }

    void "a field keeps its place in the text that was sent"() {
        given:
        start(true)

        when:
        def result = invoke('query($n: Int) { where(number: $n) }', [n: '1'])

        then:
        result.errors.isEmpty()
        result.data.where == '1:18'
    }

    void "a single value for a list is read as its element"() {
        given:
        start(true)

        when:
        def result = invoke(QUERY, [l: '3'])

        then:
        result.errors.isEmpty()
        result.data.echo.contains('[3]')
    }

    void "a value that cannot be read, and a literal in the document, stay errors: #query"() {
        given:
        start(true)

        expect:
        invoke(query, variables).errors.size() == 1

        where:
        query                                      | variables
        QUERY                                      | [n: '5.5']
        QUERY                                      | [n: ' 5 ']
        QUERY                                      | [f: 'yes']
        '{ echo(number: "5") }'                    | [:]
    }

    @Introspected
    static class Nested {
        Integer number
        String text
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String where(Integer number, DataFetchingEnvironment environment) {
            def at = environment.field.sourceLocation
            "${at.line}:${at.column}"
        }

        String echo(Integer number, Double price, Boolean flag, String text, List<Integer> numbers, Nested nested) {
            [number, price, flag, text, numbers, nested?.number, nested?.text].join(' ')
        }
    }
}
