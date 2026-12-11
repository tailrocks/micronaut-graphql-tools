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
import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory
import io.micronaut.graphql.tools.internal.wiring.GraphQLRuntimeWiringGenerator

class UnreachableTypesSpec extends AbstractSpec {

    static final String SPEC_NAME = "UnreachableTypesSpec"

    static final Map NOT_STRICT = ['micronaut.graphql.tools.checks.unreachable-value-type': 'ignore']

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  item: Item
}

type Item {
  name: String
}

type Orphan {
  id: ID
}

type Lonely {
  id: ID
  orphan: Orphan
}

union Stray = Orphan | Lonely

interface Shape {
  area: Float
}

enum Color {
  RED
}

input Filter {
  name: String
}
"""

    ListAppender<ILoggingEvent> appender

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        generatorLogger().addAppender(appender)
    }

    void cleanup() {
        generatorLogger().detachAppender(appender)
    }

    void "allow-unreachable listing every unreachable type lets the schema build, and the exemption is logged"() {
        given:
        startContext(SCHEMA, SPEC_NAME,
                ['micronaut.graphql.tools.allow.unreachable': ['Stray', 'Orphan', 'Lonely', 'Shape']] + NOT_STRICT)

        when:
        def result = executeQuery("""
{
    item { name }
    orphan: __type(name: "Orphan") { name }
}
""")

        then:
        result.errors.isEmpty()
        result.data.item == [name: 'item']
        result.data.orphan == [name: 'Orphan']
        appender.list.any {
            it.level == Level.INFO && it.formattedMessage == "Unreachable types allowed by " +
                    "micronaut.graphql.tools.allow.unreachable use graphql-java's default data fetchers: " +
                    "Lonely, Orphan, Shape, Stray"
        }
    }

    void "checks.unreachable-type=ignore logs no finding for the unreachable types"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.checks.unreachable-type': 'ignore'] + NOT_STRICT)

        when:
        def result = executeQuery("""
{
    item { name }
}
""")

        then:
        result.errors.isEmpty()
        appender.list.findAll { it.formattedMessage.contains('unreachable') && it.level.isGreaterOrEqual(Level.WARN) }.isEmpty()
    }

    void "checks.unreachable-type=warn lets the schema build and logs every unreachable type"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.checks.unreachable-type': 'warn'] + NOT_STRICT)

        when:
        def result = executeQuery("""
{
    item { name }
    __schema { types { name } }
}
""")

        then:
        result.errors.isEmpty()
        result.data.item == [name: 'item']
        result.data.__schema.types*.name.containsAll(['Lonely', 'Orphan', 'Shape', 'Stray'])
        appender.list.any {
            it.level == Level.WARN && it.formattedMessage == "[unreachable-type] " +
                    "micronaut.graphql.tools.checks.unreachable-type is warn, so the startup goes on:\n  " +
                    "Lonely (type)\n  Orphan (type)\n  Shape (interface)\n  Stray (union)"
        }
    }

    private static Logger generatorLogger() {
        return (Logger) LoggerFactory.getLogger(GraphQLRuntimeWiringGenerator)
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Item item() {
            return new Item()
        }
    }

    @GraphQLType
    static class Item {
        String name = 'item'
    }

}
