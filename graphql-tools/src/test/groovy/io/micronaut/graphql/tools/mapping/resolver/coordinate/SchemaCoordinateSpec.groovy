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
package io.micronaut.graphql.tools.mapping.resolver.coordinate

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

class SchemaCoordinateSpec extends AbstractSpec {

    static final String SPEC_NAME = "SchemaCoordinateSpec"

    ListAppender<ILoggingEvent> appender

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        generatorLogger().addAppender(appender)
    }

    void cleanup() {
        generatorLogger().detachAppender(appender)
    }

    void "a coordinate of an allowed unreachable type is not bound, and that is logged"() {
        given:
        startContext("""
schema {
  query: Query
}

type Query {
  book(id: ID!): Book
}

type Book {
  id: ID!
  title: String!
}

type Draft {
  note: String
}
""", SPEC_NAME + ".unreachable", [
                'micronaut.graphql.tools.allow.unreachable': ['Draft'],
                'micronaut.graphql.tools.strict'           : false
        ])

        when:
        def result = executeQuery('{ book(id: "1") { id } }')

        then:
        result.errors.isEmpty()
        result.data.book == [id: '1']
        appender.list.any {
            it.level == Level.WARN && it.formattedMessage == "Methods whose @GraphQLSchemaCoordinate names an " +
                    "unreachable type are not bound: @GraphQLSchemaCoordinate(\"Draft.note\") on " +
                    "${DraftResolver.name} note(${Draft.name} draft)"
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".unreachable")
    @Singleton
    @GraphQLRootResolver
    static class DraftQuery {
        Book book(String id) {
            return new Book(id: id, title: "Title " + id)
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".unreachable")
    @Singleton
    @GraphQLTypeResolver(Draft.class)
    static class DraftResolver {
        @GraphQLSchemaCoordinate("Draft.note")
        String note(Draft draft) {
            return 'note'
        }
    }

    @GraphQLType
    static class Draft {
    }

    @GraphQLType
    static class Book {
        String id
        String title
    }

    private static Logger generatorLogger() {
        (Logger) LoggerFactory.getLogger("io.micronaut.graphql.tools.internal.wiring.GraphQLRuntimeWiringGenerator")
    }

}
