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

import graphql.parser.MultiSourceReader
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import io.micronaut.graphql.tools.exceptions.SchemaBindingException

class BindingFailuresSpec extends AbstractSpec {

    static final String SPEC_NAME = "BindingFailuresSpec"

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  book: Book
  count: Int
  missing: String
}

type Book {
  title: String!
  isbn: String!
}
"""

    void "the failures of one binding error are exposed through the exception API (message text: corpus failure/three-binding-failures)"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.BINDING_FAILURES

        SchemaBindingException failures = e.cause
        failures.failures*.coordinate == ['Book.isbn', 'Query.count', 'Query.missing']
        failures.cause.is(failures.failures[0])
        failures.getCode() == BindingCode.BINDING_FAILURES
        failures.failures*.getCode() == [BindingCode.FIELD_NOT_BOUND, BindingCode.INCORRECT_CLASS_MAPPING, BindingCode.FIELD_NOT_BOUND]
        failures.suppressed.toList() == failures.failures.drop(1)
    }

    void "a single failure is thrown as is, with its coordinate and source location"() {
        given:
        startContext(SCHEMA.replace('  count: Int\n  missing: String\n', ''), SPEC_NAME)

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.FIELD_NOT_BOUND
        e.cause.mappingContext.coordinate == 'Book.isbn'
        e.cause.mappingContext.sourceLocation.line == 12
        e.cause.mappingContext.sourceLocation.column == 3
    }

    void "the source name of the schema file is part of the location"() {
        given:
        TypeDefinitionRegistry registry = new SchemaParser().parse(MultiSourceReader.newMultiSourceReader()
                .string(SCHEMA.replace('  count: Int\n  missing: String\n', ''), 'books.graphqls')
                .build())
        applicationContext = ApplicationContext.builder(['spec.name': SPEC_NAME, 'micronaut.graphql.tools.eager-init': false], 'test')
                .singletons(registry)
                .start()

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause.message.contains('\n  GraphQL coordinate: Book.isbn (books.graphqls, line 12, column 3)')
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Book book() {
            return new Book(title: 'Dune')
        }

        String count() {
            return 'one'
        }
    }

    @GraphQLType
    static class Book {
        String title
    }

}
