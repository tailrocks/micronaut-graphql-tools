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
import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicInteger

/** The caches of the loaders that a contributor looks up, which happens before the operation is known to be a subscription. */
class SubscriptionContributorLoaderSpec extends AbstractSpec {

    static final String SPEC = 'SubscriptionContributorLoaderSpec'

    static final AtomicInteger LOADS = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  event: Event!
}

type Subscription {
  events(count: Int!): Event!
}

type Event {
  own: String!
  shared: String!
  mapped: String!
  included: String!
}
"""

    static final Map CONFIG = [
            'micronaut.graphql.tools.execution.shared-data-loaders.shared-loader.scope'             : 'global',
            'micronaut.graphql.tools.execution.shared-data-loaders.shared-loader.max-size'          : 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.mapped-loader.scope'             : 'global',
            'micronaut.graphql.tools.execution.shared-data-loaders.mapped-loader.max-size'          : 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.included-loader.scope'           : 'global',
            'micronaut.graphql.tools.execution.shared-data-loaders.included-loader.max-size'        : 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.included-loader.in-subscriptions': true,
    ]

    void setup() {
        LOADS.set(0)
    }

    void "a loader that a contributor looked up caches nothing from one subscription event to the next: #field"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        assert invoke("{ event { ${field} } }".toString()).errors.isEmpty()

        when:
        def result = invoke("subscription { events(count: 3) { ${field} } }".toString())
        def events = Flux.from(result.<Publisher<ExecutionResult>> getData()).collectList().block()

        then: 'each event loads the key again'
        events.every { it.errors.isEmpty() }
        events*.data*.events*.get(field) == ['k#2', 'k#3', 'k#4']

        where:
        field << ['own', 'shared', 'mapped']
    }

    void "a query keeps the cache of a loader that a contributor looked up, and in-subscriptions keeps the shared cache"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def query = invoke('{ a: event { own } b: event { own } }')
        def first = invoke('{ event { included } }')
        def result = invoke('subscription { events(count: 2) { included } }')
        def events = Flux.from(result.<Publisher<ExecutionResult>> getData()).collectList().block()

        then:
        query.data == [a: [own: 'k#1'], b: [own: 'k#1']]
        first.data.event.included == 'k#2'
        events*.data*.events*.included == ['k#2', 'k#2']
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class LookingUpContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            ['ownLoader', 'sharedLoader', 'mappedLoader', 'includedLoader'].each {
                request.executionInput.dataLoaderRegistry.getDataLoader(it)
            }
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('ownLoader')
    static class OwnLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int load = LOADS.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + load })
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('sharedLoader')
    static class SharedLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int load = LOADS.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + load })
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('includedLoader')
    static class IncludedLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int load = LOADS.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + load })
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Named('mappedLoader')
    static class MappedLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int load = LOADS.incrementAndGet()
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + load] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Event event() {
            new Event()
        }

        Publisher<Event> events(int count) {
            Flux.range(0, count).map { new Event() }
        }
    }

    @GraphQLType
    static class Event {
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLTypeResolver(Event)
    static class EventResolver {
        CompletionStage<String> own(Event event, DataFetchingEnvironment environment) {
            load(environment, 'ownLoader')
        }

        CompletionStage<String> shared(Event event, DataFetchingEnvironment environment) {
            load(environment, 'sharedLoader')
        }

        CompletionStage<String> mapped(Event event, DataFetchingEnvironment environment) {
            load(environment, 'mappedLoader')
        }

        CompletionStage<String> included(Event event, DataFetchingEnvironment environment) {
            load(environment, 'includedLoader')
        }

        private static CompletionStage<String> load(DataFetchingEnvironment environment, String name) {
            environment.<DataLoader<String, String>> getDataLoader(name).load('k')
        }
    }
}
