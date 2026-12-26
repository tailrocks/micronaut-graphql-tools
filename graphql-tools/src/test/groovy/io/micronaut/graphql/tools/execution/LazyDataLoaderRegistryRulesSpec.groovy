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
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.internal.execution.LazyDataLoaderRegistry
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.dataloader.MappedBatchLoader
import org.intellij.lang.annotations.Language
import spock.lang.IgnoreIf
import spock.lang.PendingFeature

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * The documented rules of the registry of an execution that DataLoaderSpec does not state: the one-argument
 * register of java-dataloader 5 and later, and the cache of a loader that a contributor registers.
 */
class LazyDataLoaderRegistryRulesSpec extends AbstractSpec {

    static final String SPEC = 'LazyDataLoaderRegistryRulesSpec'

    static final AtomicInteger CONTRIBUTED_BATCHES = new AtomicInteger()
    static final List<List<String>> CONTRIBUTED_KEYS = Collections.synchronizedList([])
    static final List<DataLoaderRegistry> REGISTRIES = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  authors(count: Int!): [Author!]!
  hello(prefix: String!): String
}

type Author {
  id: ID!
  book: String
}
"""

    void setup() {
        CONTRIBUTED_BATCHES.set(0)
        CONTRIBUTED_KEYS.clear()
        REGISTRIES.clear()
    }

    void "a loader that a contributor registers caches for its execution only: one batch per execution, and a second execution starts with an empty cache"() {
        given:
        startContext(SCHEMA, SPEC)

        when: 'two fields load the same key in one execution'
        def first = invoke('{ x: hello(prefix: "a") y: hello(prefix: "a") }')

        then:
        first.errors.isEmpty()
        first.data == [x: 'contributed:a', y: 'contributed:a']
        CONTRIBUTED_BATCHES.get() == 1
        CONTRIBUTED_KEYS == [['a']]

        when: 'the same key is loaded by a second execution'
        def second = invoke('{ hello(prefix: "a") }')

        then: 'the second execution batches the key again: it does not read the cache of the first'
        second.errors.isEmpty()
        second.data.hello == 'contributed:a'
        CONTRIBUTED_BATCHES.get() == 2
        REGISTRIES.size() == 3
        REGISTRIES.every { it instanceof LazyDataLoaderRegistry }
        !REGISTRIES[0].is(REGISTRIES[2])
    }

    @IgnoreIf({ !DataLoaderRegistry.methods.any { it.name == 'register' && it.parameterCount == 1 } })
    @PendingFeature(reason = 'tracked in #1391: the one-argument register(DataLoader) is not guarded on java-dataloader 5+')
    void "the one-argument register rejects a loader under the name that a loader bean serves, as the two-argument register does"() {
        given:
        startContext(SCHEMA, SPEC)
        invoke('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()
        DataLoaderRegistry own = new DataLoaderRegistry()
        own.register('bookLoader', DataLoaderFactory.newDataLoader({ List<String> keys ->
            CompletableFuture.completedFuture(keys.collect { 'own:' + it })
        } as BatchLoader<String, String>))
        DataLoader<String, String> named = own.getDataLoader('bookLoader')

        when: 'the loader is registered under the name that the loader bean serves'
        registry.register(named)

        then: 'the registration is rejected, as the two-argument register rejects it'
        thrown(IllegalArgumentException)

        when: 'the name is looked up after the rejected registration'
        DataLoader<String, String> byName = registry.getDataLoader('bookLoader')
        def loaded = byName.load('k')
        byName.dispatch()

        then: 'the lookup still returns the bean loader that serves the book field'
        loaded.get(5, TimeUnit.SECONDS) == 'book-k'
    }

    void "the function of computeIfAbsent runs while another thread makes the first use of a loader bean"() {
        given: 'a registry whose bean loader was not used yet, and a name that shares a bin of its map with that loader'
        startContext(SCHEMA, SPEC)
        invoke('{ hello(prefix: "a") }')
        DataLoaderRegistry registry = REGISTRIES.last()
        Closure<Integer> bin = { String name -> (name.hashCode() ^ (name.hashCode() >>> 16)) & 15 }
        String name = (0..1000).collect { 'other' + it }.find { bin(it) == bin('bookLoader') }
        AtomicBoolean finished = new AtomicBoolean()

        when: 'the function waits for a thread that uses the bean loader'
        def computed = registry.computeIfAbsent(name, { String key ->
            Thread first = Thread.startDaemon { registry.getDataLoader('bookLoader') }
            first.join(5000)
            finished.set(!first.alive)
            DataLoaderFactory.newDataLoader({ List<String> keys -> CompletableFuture.completedFuture(keys) } as BatchLoader<String, String>)
        })

        then:
        finished.get()
        computed != null
        registry.getDataLoader(name) != null
    }

    void "computeIfAbsent does not replace a loader that another thread registers under the name at the same time"() {
        given:
        startContext(SCHEMA, SPEC)
        invoke('{ hello(prefix: "a") }')
        DataLoaderRegistry registry = REGISTRIES.last()
        def batch = { List<String> keys -> CompletableFuture.completedFuture(keys) } as BatchLoader<String, String>
        // the registering thread starts at another moment of the call each time
        int rounds = 20_000
        def lost = new AtomicInteger()
        def round = new CyclicBarrier(2)
        DataLoader[] own = (0..<rounds).collect { DataLoaderFactory.newDataLoader(batch) } as DataLoader[]
        DataLoader[] made = (0..<rounds).collect { DataLoaderFactory.newDataLoader(batch) } as DataLoader[]

        when:
        def registering = CompletableFuture.runAsync {
            for (int i = 0; i < rounds; i++) {
                round.await(10, TimeUnit.SECONDS)
                for (int spin = 0; spin < i % 200; spin++) {
                    Thread.onSpinWait()
                }
                registry.register('raced' + i, own[i])
            }
        }
        for (int i = 0; i < rounds; i++) {
            DataLoader mine = made[i]
            round.await(10, TimeUnit.SECONDS)
            registry.computeIfAbsent('raced' + i, { String key -> mine })
        }
        registering.get(30, TimeUnit.SECONDS)
        for (int i = 0; i < rounds; i++) {
            if (registry.getDataLoader('raced' + i).is(made[i])) {
                lost.incrementAndGet()
            }
        }

        then: 'register always wins: it replaces the computed loader, or was there first'
        lost.get() == 0
    }

    // ---- the resolvers and the beans

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        List<Author> authors(int count) {
            (0..<count).collect { new Author(id: it.toString()) }
        }

        CompletionStage<String> hello(String prefix, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            environment.getDataLoader('contributed').load(prefix)
        }
    }

    @GraphQLType
    static class Author {
        String id
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLTypeResolver(Author)
    static class AuthorResolver {
        CompletionStage<String> book(Author author, DataLoader<String, String> loader, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            loader.load(author.id)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class BookLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'book-' + it] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    static class RegisteringContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            request.executionInput.dataLoaderRegistry.register('contributed', DataLoaderFactory.newDataLoader({ List<String> keys ->
                CONTRIBUTED_BATCHES.incrementAndGet()
                CONTRIBUTED_KEYS << new ArrayList<String>(keys)
                CompletableFuture.completedFuture(keys.collect { 'contributed:' + it })
            } as BatchLoader<String, String>))
        }
    }
}
