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

import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.intellij.lang.annotations.Language
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Executions that join one load of a shared loader go on independently: the fields below the loaded value of one do not
 * run before those of another.
 */
class SharedJoinSpec extends AbstractSpec {

    static final String SPEC_NAME = 'SharedJoinSpec'

    static volatile CompletableFuture<Void> loadGate
    static volatile CountDownLatch release
    static final AtomicInteger LOADS = new AtomicInteger()
    static final AtomicInteger CHILDREN = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  listed: Item
  mapped: Item
  joined(key: String!): String
}

type Item {
  slow: String
}
"""

    void setup() {
        loadGate = new CompletableFuture<>()
        release = new CountDownLatch(1)
        LOADS.set(0)
        CHILDREN.set(0)
    }

    List<CompletableFuture> executions = []

    void cleanup() {
        // a child of this feature that is still blocked must be gone before the next feature counts its own
        release.countDown()
        executions.each { it.get(10, TimeUnit.SECONDS) }
    }

    void 'two executions that join one load of the #loader loader go on in parallel'() {
        given:
        String entries = 'micronaut.graphql.tools.execution.shared-data-loaders.'
        startContext(SCHEMA, SPEC_NAME, [(entries + 'listLoader.scope'): 'global', (entries + 'listLoader.max-size'): 10,
                                          (entries + 'mapLoader.scope'): 'global', (entries + 'mapLoader.max-size'): 10])

        when: 'both executions wait for the one load'
        def first = invokeAsync("{ $loader { slow } }").toFuture()
        def second = invokeAsync("{ $loader { slow } }").toFuture()
        executions.addAll([first, second])
        new PollingConditions(timeout: 5).eventually { assert LOADS.get() == 1 }
        Thread.sleep(300)
        CompletableFuture.runAsync { loadGate.complete(null) }

        then: 'the child of one of them blocks, and the other execution still completes'
        CompletableFuture.anyOf(first, second).get(5, TimeUnit.SECONDS).data == [(loader): [slow: 'v']]
        LOADS.get() == 1

        when:
        release.countDown()

        then:
        first.get(5, TimeUnit.SECONDS).errors.isEmpty()
        second.get(5, TimeUnit.SECONDS).errors.isEmpty()

        where:
        loader << ['listed', 'mapped']
    }

    void 'a resolver that joins a shared load gets its value: #requests request(s), #keys key(s), #threads thread(s)'() {
        given:
        String entries = 'micronaut.graphql.tools.execution.shared-data-loaders.'
        startContext(SCHEMA, SPEC_NAME, [(entries + 'listLoader.scope'): 'global', (entries + 'listLoader.max-size'): 10,
                                          'micronaut.graphql.tools.execution.executor': 'joining',
                                          'micronaut.executors.joining.type': 'fixed', 'micronaut.executors.joining.n-threads': threads])

        when: 'the load is completed by a thread that is not of the executor, while the resolvers wait'
        executions.addAll((0..<requests).collect { invokeAsync("{ joined(key: \"k${it % keys}\") }".toString()).toFuture() })
        new PollingConditions(timeout: 5).eventually { assert LOADS.get() >= 1 }
        Thread.sleep(300)
        CompletableFuture.runAsync { loadGate.complete(null) }

        then:
        executions.every { it.get(5, TimeUnit.SECONDS).data == [joined: 'v'] }

        where:
        threads | requests | keys
        1       | 1        | 1
        1       | 4        | 1
        4       | 4        | 1
        4       | 4        | 4
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class ListLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            LOADS.incrementAndGet()
            loadGate.thenApply { keys.collect { 'v' } }
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class MapLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            LOADS.incrementAndGet()
            loadGate.thenApply { keys.collectEntries { [(it): 'v'] } }
        }
    }

    @GraphQLType
    static class Item {
        String value
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String joined(String key, DataFetchingEnvironment environment) {
            def loader = environment.<DataLoader<String, String>> getDataLoader('listLoader')
            def value = loader.load(key)
            loader.dispatch()
            value.join()
        }

        CompletionStage<Item> listed(DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('listLoader').load('k').thenApply { new Item(value: it) }
        }

        CompletionStage<Item> mapped(DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('mapLoader').load('k').thenApply { new Item(value: it) }
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Item)
    static class ItemFields {
        String slow(Item item) {
            if (CHILDREN.incrementAndGet() == 1) {
                release.await(20, TimeUnit.SECONDS)
            }
            item.value
        }
    }
}
