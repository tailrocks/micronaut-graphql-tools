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
import graphql.ExecutionResult
import graphql.execution.DataFetcherResult
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.Unroll

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/**
 * The startup rules for publishers (a Publisher on a non-list field, in a list, on a property, a subscription that is not a
 * Publisher) are corpus cases under wrapper/ (subscription-*, publisher-*). This spec keeps the subscription events, which
 * are a live stream of results and not a JSON result.
 */
class PublisherReturnTypeSpec extends AbstractSpec {

    static final String SPEC_NAME = "PublisherReturnTypeSpec"

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  hello: String
}

type Subscription {
  ticks: Int!
  items: Item!
  asyncNames: String
  wrappedItems: Item
}

type Item {
  name: String!
  label: String!
}
"""

    @Unroll
    void "subscription #subscription emits #expected"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        when:
        ExecutionResult result = executeQuery(subscription)

        then:
        result.errors.isEmpty()
        result.data instanceof Publisher

        when:
        List<ExecutionResult> events = Flux.from((Publisher<ExecutionResult>) result.data)
                .collectList()
                .block(Duration.ofSeconds(10))

        then:
        events*.errors.flatten().isEmpty()
        events*.data == expected

        where:
        subscription                                  | expected
        "subscription { ticks }"                      | [[ticks: 1], [ticks: 2], [ticks: 3]]
        "subscription { items { name label } }"       | [[items: [name: 'a', label: 'a@null']], [items: [name: 'b', label: 'b@null']]]
        "subscription { asyncNames }"                 | [[asyncNames: 'x'], [asyncNames: 'y']]
        "subscription { wrappedItems { name label } }" | [[wrappedItems: [name: 'c', label: 'c@event-c']]]
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String hello() {
            return 'hello'
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Subscription {
        Publisher<Integer> ticks() {
            return Flux.just(1, 2, 3)
        }

        Flux<Item> items() {
            return Flux.just(new Item('a'), new Item('b'))
        }

        CompletionStage<Publisher<String>> asyncNames() {
            return CompletableFuture.completedFuture(Flux.just('x', 'y'))
        }

        Publisher<DataFetcherResult<Item>> wrappedItems() {
            return Flux.just(DataFetcherResult.<Item> newResult().data(new Item('c')).localContext('event-c').build())
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Item)
    static class ItemResolver {
        String label(Item item, DataFetchingEnvironment env) {
            return item.name + '@' + env.getLocalContext()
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
