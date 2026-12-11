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
package io.micronaut.graphql.tools.mapping.precedence

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.internal.wiring.GraphQLRuntimeWiringGenerator
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/**
 * The rows of the precedence rule that the binding corpus cannot express: a log line and a startup failure that is
 * not a binding finding (a {@code ConfigurationException}). The verdict rows live in the corpus under
 * {@code precedence/}.
 */
class FieldBindingPrecedenceSpec extends AbstractSpec {

    static final String SPEC_NAME = "FieldBindingPrecedenceSpec"

    @Language("GraphQL")
    static final String UNMARKED_SCHEMA = """
schema {
  query: Query
}

directive @computed on FIELD_DEFINITION

scalar Long

type Query {
  items: [Item!]!
}

type Item {
  name: String!
  price: Long!
}
"""

    void "resolver-first and property-first log the ambiguity at WARN with the field and both members (#precedence)"() {
        given:
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = (Logger) LoggerFactory.getLogger(GraphQLRuntimeWiringGenerator)
        logger.addAppender(appender)

        when:
        startContext(UNMARKED_SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.precedence': precedence])
        getGraphQLBean()

        then:
        def warnings = appender.list.findAll { it.level == Level.WARN }*.formattedMessage
        warnings.size() == 1
        warnings[0].contains("micronaut.graphql.tools.precedence is ${precedence}")
        warnings[0].contains('Item.price')
        warnings[0].contains("${Item.name} getPrice()")
        warnings[0].contains("${ItemResolver.name} price(${Item.name} item)")

        cleanup:
        logger.detachAppender(appender)

        where:
        precedence << ['resolver-first', 'property-first']
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        List<Item> items() {
            return [new Item(name: 'pen'), new Item(name: 'ink')]
        }
    }

    @GraphQLType
    static class Item {
        String name
        Long price
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Item.class)
    static class ItemResolver {
        CompletionStage<Long> price(Item item) {
            return CompletableFuture.completedFuture(3L)
        }
    }

    void "a resolver directive that the schema does not declare fails the startup"() {
        given:
        startContext(UNMARKED_SCHEMA, SPEC_NAME + ".getterOnly", ['micronaut.graphql.tools.resolver-directives': ['computed', 'missing', 'absent']])

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof ConfigurationException
        e.cause.message == "micronaut.graphql.tools.resolver-directives lists directives that the schema does not declare: absent, missing."
    }

    @Requires(property = 'spec.name', value = SPEC_NAME + ".getterOnly")
    @Singleton
    @GraphQLRootResolver
    static class GetterOnlyQuery {
        List<Item> items() {
            return [new Item(name: 'pen', price: 1L), new Item(name: 'ink', price: 2L)]
        }
    }
}
