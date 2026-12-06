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

import jakarta.inject.Singleton
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import org.intellij.lang.annotations.Language
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.binding.BindingCode

class AggregatedFindingsSpec extends AbstractSpec {

    static final String SPEC_NAME = "AggregatedFindingsSpec"

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  book: Book
  author: Author
}

type Book {
  title: String!
  summary: String!
}

type Author {
  name: String!
}

type Draft {
  note: String
}
"""

    void "an unreachable type, a stale coordinate and an unbound public method fail once, listing all three"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.BINDING_FAILURES

        SchemaBindingException failures = e.cause
        failures.failures*.getCode() == [BindingCode.UNREACHABLE_TYPE, BindingCode.UNKNOWN_SCHEMA_COORDINATE, BindingCode.STRICT_FINDINGS]
        failures.message.startsWith("[binding-failures] The schema cannot be bound: 3 errors.\n  1) [unreachable-type] ")
        failures.message.contains("\n  2) [unknown-schema-coordinate] Invalid @GraphQLSchemaCoordinate declarations:")
        failures.message.contains("\n  3) [strict-findings] The strict checks found problems in the binding of the schema:")
        failures.message.contains("Draft (type)")
        failures.message.contains("the method is not bound to Book.summary")
        failures.message.contains("${Query.name}#helper(java.lang.String) binds no schema field")
    }

    void "with strict false the strict findings are warnings, an explicit check still fails, and the failures are reported together"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.strict': false,
                                         'micronaut.graphql.tools.checks.unreachable-type': 'fail'])

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.BINDING_FAILURES
        e.cause.failures*.getCode() == [BindingCode.UNREACHABLE_TYPE, BindingCode.UNKNOWN_SCHEMA_COORDINATE]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Book book() {
            return new Book(title: 'Dune')
        }

        Author author() {
            return new Author(name: 'Jane')
        }

        String helper(String value) {
            return value
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Book.class)
    static class BookResolver {
        String summary(Book book) {
            return "Summary of " + book.title
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Author.class)
    static class AuthorResolver {
        @GraphQLSchemaCoordinate("Book.summary")
        String summary(Author author) {
            return "Summary of " + author.name
        }
    }

    @GraphQLType
    static class Book {
        String title
    }

    @GraphQLType
    static class Author {
        String name
    }
}
