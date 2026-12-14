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
package io.micronaut.graphql.tools.mapping.returntype

import jakarta.inject.Singleton
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono

import java.util.concurrent.atomic.AtomicInteger

/**
 * The rows of the publisher adaptation that need a hook into the running application: the subscription and cancellation
 * counts of a Mono and the class of the data fetcher of a field. The execution results, the error signals and the startup
 * rules are corpus cases under wrapper/ (#807).
 */
class PublisherAdaptationSpec extends AbstractSpec {

    static final String SPEC_NAME = "PublisherAdaptationSpec"

    static final AtomicInteger SUBSCRIPTIONS = new AtomicInteger()
    static final AtomicInteger CANCELLATIONS = new AtomicInteger()

    @Language("GraphQL")
    static final String SCHEMA = """
type Query {
  one(id: Int!): Item
  plain: String
  counted: Item
}

type Item {
  name: String!
}
"""

    void setup() {
        SUBSCRIPTIONS.set(0)
        CANCELLATIONS.set(0)
    }

    void "each call subscribes once, and a Mono is cancelled after its value"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        executeQuery('{ counted { name } }')
        executeQuery('{ counted { name } }')

        then:
        SUBSCRIPTIONS.get() == 2
        CANCELLATIONS.get() == 2
    }

    void "a field that is not reactive keeps its plain data fetcher, and a reactive one is adapted inside the async boundary"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        def schema = getGraphQLBean().graphQLSchema
        def queryType = schema.queryType

        expect:
        schema.codeRegistry.getDataFetcher(queryType, queryType.getFieldDefinition('plain')).getClass().simpleName ==
                'MicronautExecutableMethodDataFetcher'
        schema.codeRegistry.getDataFetcher(queryType, queryType.getFieldDefinition('one')).getClass().simpleName ==
                'AsyncBoundaryDataFetcher'
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Mono<Item> one(int id) {
            return Mono.just(new Item('item-' + id))
        }

        String plain() {
            return 'plain'
        }

        Mono<Item> counted() {
            return Mono.just(new Item('c')).doOnSubscribe { SUBSCRIPTIONS.incrementAndGet() }
                    .doOnCancel { CANCELLATIONS.incrementAndGet() }
        }
    }

    @GraphQLType
    static class Item {
        final String name

        Item(String name) {
            this.name = name
        }
    }
}
