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

import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.BeanProvider
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.intellij.lang.annotations.Language

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * A field that {@code @ExecuteOn} moves to another executor and that loads through a {@code DataLoader}: the load is
 * queued after graphql-java has fetched the field, and the operation still completes.
 */
class HoppedFieldDataLoaderSpec extends AbstractSpec {

    static final String SPEC_NAME = 'HoppedFieldDataLoaderSpec'
    static final List<String> KEYS = Collections.synchronizedList([])
    static final int RUNS = 5
    static final AtomicInteger BATCHES = new AtomicInteger()
    static final Set<String> BATCH_THREADS = ConcurrentHashMap.newKeySet()
    static final AtomicReference<String> HOP_THREAD = new AtomicReference<>()
    static final AtomicReference<CountDownLatch> QUEUED = new AtomicReference<>()
    static final AtomicReference<CountDownLatch> DISPATCHED = new AtomicReference<>()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  plain(id: ID!): String
  sameExecutor(id: ID!): String
  hopIdle: String
  hop(id: ID!): String
  hopByName(id: ID!): String
  parent: Parent
  hopParent: Parent
  hopParentLoads: Parent
  parents: [Parent!]!
  node: Node
  nodes: [Node!]!
  hopGated: String
  stall(id: ID!): String
  hopHeld: Parent
  hopSignal(id: ID!): String
  nested: String
  hopRegisters(id: ID!): String
}

type Parent {
  id: ID!
  plain: String
  hop: String
  awaitsDispatch: String
}

type Node {
  name: String
  idle: String
}
"""

    void setup() {
        KEYS.clear()
        BATCHES.set(0)
        BATCH_THREADS.clear()
        QUEUED.set(new CountDownLatch(1))
        DISPATCHED.set(new CountDownLatch(1))
        startContext(SCHEMA, SPEC_NAME, ['micronaut.executors.hop.type': 'fixed', 'micronaut.executors.hop.n-threads': 4])
    }

    void 'an operation completes: #query'() {
        expect:
        (1..RUNS).each {
            def result = invoke(query)
            assert result.errors.isEmpty()
            assert result.data == expected
        }

        where:
        query                                             || expected
        '{ plain(id: "a") }'                              || [plain: 'v-a']
        '{ sameExecutor(id: "a") }'                       || [sameExecutor: 'v-a']
        '{ hopIdle }'                                     || [hopIdle: 'idle']
        '{ hopIdle plain(id: "a") }'                      || [hopIdle: 'idle', plain: 'v-a']
        '{ hopParent { plain } }'                         || [hopParent: [plain: 'v-p']]
        '{ hop(id: "a") }'                                || [hop: 'v-a']
        '{ hopByName(id: "a") }'                          || [hopByName: 'v-a']
        '{ hop(id: "a") plain(id: "b") }'                 || [hop: 'v-a', plain: 'v-b']
        '{ plain(id: "b") hop(id: "a") }'                 || [plain: 'v-b', hop: 'v-a']
        '{ hop(id: "a") plain(id: "a") }'                 || [hop: 'v-a', plain: 'v-a']
        '{ hop(id: "a") other: hop(id: "b") }'            || [hop: 'v-a', other: 'v-b']
        '{ hopByName(id: "a") other: hop(id: "b") }'      || [hopByName: 'v-a', other: 'v-b']
        '{ hopParentLoads { id } }'                       || [hopParentLoads: [id: 'v-a']]
        '{ hopParentLoads { plain hop } }'                || [hopParentLoads: [plain: 'v-v-a', hop: 'v-v-a']]
        '{ parent { hop } }'                              || [parent: [hop: 'v-p']]
        '{ hopParent { hop } }'                           || [hopParent: [hop: 'v-p']]
        '{ hop(id: "a") node { name } }'                  || [hop: 'v-a', node: [name: 'v-n']]
        '{ node { name } hop(id: "a") }'                  || [node: [name: 'v-n'], hop: 'v-a']
    }

    void 'every field of a list whose method hops gets its value, and every key is loaded'() {
        expect:
        (1..RUNS).each {
            KEYS.clear()
            def result = invoke('{ parents { hop } }')
            assert result.errors.isEmpty()
            assert result.data.parents*.hop == (0..<10).collect { 'v-' + it }
            assert KEYS.toSet() == (0..<10).collect { it.toString() }.toSet()
        }
    }

    void 'a hopped method that loads nothing leaves the batching of the other fields alone'() {
        when: 'each element of a list loads, and its other field hops to an executor that runs it at once'
        def result = invoke('{ nodes { name idle } }')

        then:
        result.errors.isEmpty()
        result.data.nodes*.name == (0..<10).collect { 'v-' + it }
        BATCHES.get() == 1
    }

    void 'the batch function of other fields does not run on the executor of a hop that loads nothing'() {
        when: 'the hop ends while the load of another field waits to be dispatched'
        def result = invoke('{ hopGated plain(id: "a") stall(id: "b") }')

        then:
        result.errors.isEmpty()
        result.data == [hopGated: 'idle', plain: 'v-a', stall: 'stalled']
        !BATCH_THREADS.contains(HOP_THREAD.get())
    }

    void 'the loads of the hops are dispatched before the synchronous children of a hopped field run'() {
        when:
        def result = invoke('{ hopHeld { awaitsDispatch } hopSignal(id: "b") }')

        then:
        result.errors.isEmpty()
        result.data == [hopHeld: [awaitsDispatch: 'dispatched'], hopSignal: 'v-b']
    }

    void 'an execution that runs with a copy of the context of another one counts its own hops'() {
        when:
        def result = invoke('{ nested }')

        then:
        result.errors.isEmpty()
        result.data.nested == 'v-x'
    }

    void 'a hopped method that registers a loader and loads through it gets its value'() {
        when:
        def result = invoke('{ hopRegisters(id: "a") }')

        then:
        result.errors.isEmpty()
        result.data.hopRegisters == 'own-a'
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @Named('direct')
    static class DirectExecutor extends AbstractExecutorService {
        @Override
        void execute(Runnable task) {
            task.run()
        }

        @Override
        void shutdown() {
        }

        @Override
        List<Runnable> shutdownNow() {
            []
        }

        @Override
        boolean isShutdown() {
            false
        }

        @Override
        boolean isTerminated() {
            false
        }

        @Override
        boolean awaitTermination(long timeout, TimeUnit unit) {
            true
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    static class ValueLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            KEYS.addAll(keys)
            BATCHES.incrementAndGet()
            BATCH_THREADS.add(Thread.currentThread().name)
            DISPATCHED.get().countDown()
            CompletableFuture.completedFuture(keys.collect { 'v-' + it })
        }
    }

    @GraphQLType
    static class Parent {
        String id
    }

    @GraphQLType
    static class Node {
        String id = 'n'
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        private final BeanProvider<GraphQL> graphQl

        Query(BeanProvider<GraphQL> graphQl) {
            this.graphQl = graphQl
        }

        List<Node> nodes() {
            (0..<10).collect { new Node(id: it.toString()) }
        }

        @ExecuteOn('hop')
        String hopGated() {
            HOP_THREAD.set(Thread.currentThread().name)
            QUEUED.get().await(5, TimeUnit.SECONDS)
            'idle'
        }

        // runs after the fields before it have queued their loads, and holds back graphql-java while the gated hop ends
        String stall(String id) {
            QUEUED.get().countDown()
            Thread.sleep(200)
            'stalled'
        }

        @ExecuteOn('hop')
        Parent hopHeld() {
            QUEUED.get().await(5, TimeUnit.SECONDS)
            // the other hop ends, and graphql-java attaches to this field
            Thread.sleep(100)
            new Parent(id: 'held')
        }

        @ExecuteOn('hop')
        CompletionStage<String> hopSignal(String id, DataLoader<String, String> valueLoader) {
            def value = valueLoader.load(id)
            QUEUED.get().countDown()
            value
        }

        @ExecuteOn('hop')
        String nested(DataFetchingEnvironment environment) {
            def own = new DataLoaderRegistry()
            own.register('valueLoader', DataLoaderFactory.newDataLoader({ List<String> keys ->
                CompletableFuture.completedFuture(keys.collect { 'v-' + it })
            } as BatchLoader<String, String>))
            Map<Object, Object> context = [:]
            environment.graphQlContext.stream().forEach { context.put(it.key, it.value) }
            def input = ExecutionInput.newExecutionInput('{ hopByName(id: "x") }').graphQLContext(context).dataLoaderRegistry(own).build()
            graphQl.get().executeAsync(input).get(5, TimeUnit.SECONDS).<Map<String, Object>> getData().hopByName
        }

        @ExecuteOn('hop')
        CompletionStage<String> hopRegisters(String id, DataFetchingEnvironment environment) {
            def registry = environment.dataLoaderRegistry
            def own = DataLoaderFactory.newDataLoader({ List<String> keys ->
                CompletableFuture.completedFuture(keys.collect { 'own-' + it })
            } as BatchLoader<String, String>)
            registry.register('registeredInHop', own)
            // java-dataloader 6 registers a copy of the loader, and only that one is dispatched
            def held = registry.dataLoaders.any { it.is(own) } ? own : registry.getDataLoader('registeredInHop')
            held.load(id)
        }

        CompletionStage<String> plain(String id, DataLoader<String, String> valueLoader) {
            valueLoader.load(id)
        }

        @ExecuteOn(TaskExecutors.BLOCKING)
        CompletionStage<String> sameExecutor(String id, DataLoader<String, String> valueLoader) {
            valueLoader.load(id)
        }

        @ExecuteOn('hop')
        String hopIdle() {
            'idle'
        }

        @ExecuteOn('hop')
        CompletionStage<String> hop(String id, DataLoader<String, String> valueLoader) {
            valueLoader.load(id)
        }

        @ExecuteOn('hop')
        CompletionStage<String> hopByName(String id, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('valueLoader').load(id)
        }

        Parent parent() {
            new Parent(id: 'p')
        }

        @ExecuteOn('hop')
        Parent hopParent() {
            new Parent(id: 'p')
        }

        @ExecuteOn('hop')
        CompletionStage<Parent> hopParentLoads(DataLoader<String, String> valueLoader) {
            valueLoader.load('a').thenApply { new Parent(id: it) }
        }

        List<Parent> parents() {
            (0..<10).collect { new Parent(id: it.toString()) }
        }

        Node node() {
            new Node()
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Parent)
    static class ParentFields {
        String awaitsDispatch(Parent parent) {
            DISPATCHED.get().await(5, TimeUnit.SECONDS) ? 'dispatched' : 'waiting'
        }

        CompletionStage<String> plain(Parent parent, DataLoader<String, String> valueLoader) {
            valueLoader.load(parent.id)
        }

        @ExecuteOn('hop')
        CompletionStage<String> hop(Parent parent, DataLoader<String, String> valueLoader) {
            valueLoader.load(parent.id)
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLTypeResolver(Node)
    static class NodeFields {
        @ExecuteOn('direct')
        String idle(Node node) {
            'idle'
        }

        CompletionStage<String> name(Node node, DataLoader<String, String> valueLoader) {
            valueLoader.load(node.id)
        }
    }
}
