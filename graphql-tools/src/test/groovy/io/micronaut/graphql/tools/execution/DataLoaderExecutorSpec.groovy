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
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener
import io.micronaut.graphql.tools.internal.observer.BatchObserver
import io.micronaut.inject.qualifiers.Qualifiers
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.BatchLoaderWithContext
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.dataloader.MappedBatchLoaderWithContext
import org.intellij.lang.annotations.Language

import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

/**
 * {@code @ExecuteOn} on a batch loader bean, and the {@code data-loader-executor} key: the batch function runs on that
 * executor with the propagated context of the execution, a shared-cache hit stays inline, and a loader without either
 * runs as before.
 */
class DataLoaderExecutorSpec extends AbstractSpec {

    static final String SPEC = 'DataLoaderExecutorSpec'
    static final String UNKNOWN = SPEC + '.unknown'
    static final String SCHEDULED = SPEC + '.scheduled'
    static final String METHOD = SPEC + '.method'
    static final String ALL = 'DataLoaderExecutorSpec.*'
    static final String POOLS = 'micronaut.executors.'
    static final Map CONFIG = [(POOLS + 'loader-pool.type'): 'fixed', (POOLS + 'loader-pool.nThreads'): 1,
                               (POOLS + 'default-pool.type'): 'fixed', (POOLS + 'default-pool.nThreads'): 1]

    /** The thread that ran the batch function of each loader, by loader name. */
    static final Map<String, String> THREADS = new ConcurrentHashMap<>()
    /** The marker that the batch function of each loader saw in the propagated context. */
    static final Map<String, String> MARKERS = new ConcurrentHashMap<>()
    /** Whether the batch function of each loader received the GraphQL context of the execution, when it receives one. */
    static final Map<String, Object> CONTEXTS = new ConcurrentHashMap<>()
    static final AtomicInteger BATCHES = new AtomicInteger()
    static final Map<String, String> OBSERVED = new ConcurrentHashMap<>()
    static volatile CompletableFuture<List<String>> gate
    static volatile CountDownLatch asyncStarted
    /** Counted down when a lookup of the shared cache joined a load that another execution had started. */
    static volatile CountDownLatch JOINED

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  plain(key: String!): String
  list(key: String!): String
  listContext(key: String!): String
  mapped(key: String!): String
  mappedContext(key: String!): String
  async(key: String!): String
  probe(key: String!): String
  shared(key: String!): String
  rejected(key: String!): String
  throwing(key: String!): String
  defaultListContext(key: String!): String
  defaultMapped(key: String!): String
  defaultMappedContext(key: String!): String
  methodLevel(key: String!): String
}
"""

    record Marker(String id) implements PropagatedContextElement {
    }

    void setup() {
        THREADS.clear()
        MARKERS.clear()
        CONTEXTS.clear()
        OBSERVED.clear()
        BATCHES.set(0)
        gate = null
        asyncStarted = null
        JOINED = null
    }

    private static void seen(String loader) {
        THREADS[loader] = Thread.currentThread().name
        MARKERS[loader] = PropagatedContext.getOrEmpty().find(Marker).map { it.id() }.orElse('none')
    }

    /** Runs the operation inside a propagated context that holds a marker. */
    private def invokeWithMarker(String query) {
        def scope = PropagatedContext.getOrEmpty().plus(new Marker('request-1')).propagate()
        try {
            return invoke(query)
        } finally {
            scope.close()
        }
    }

    void "a loader with @ExecuteOn runs its batch function on that executor, and a loader without it does not"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('{ list(key: "a") plain(key: "b") }')

        then:
        result.errors.isEmpty()
        result.data.list == 'listLoader:a'
        result.data.plain == 'plain:b'
        THREADS.listLoader.startsWith('loader-pool')
        !THREADS.plainLoader.startsWith('loader-pool')
        !THREADS.plainLoader.startsWith('default-pool')
    }

    void "every flavour of loader runs on the executor with the propagated context of the execution"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invokeWithMarker("{ ${field}(key: \"k\") }")

        then:
        result.errors.isEmpty()
        result.data[field] == "${loader}:k".toString()
        THREADS[loader].startsWith('loader-pool')
        MARKERS[loader] == 'request-1'

        where:
        field           | loader
        'list'          | 'listLoader'
        'listContext'   | 'listContextLoader'
        'mapped'        | 'mappedLoader'
        'mappedContext' | 'mappedContextLoader'
    }

    void "a loader that receives a context gets the GraphQL context of the execution on the executor"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('{ listContext(key: "a") mappedContext(key: "b") }')

        then:
        result.errors.isEmpty()
        CONTEXTS.listContextLoader == true
        CONTEXTS.mappedContextLoader == true
    }

    void "the data-loader-executor key is the executor of a loader without the annotation, and the annotation wins"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.data-loader-executor': 'default-pool'])

        when:
        def result = invokeWithMarker('{ plain(key: "a") list(key: "b") }')

        then:
        result.errors.isEmpty()
        THREADS.plainLoader.startsWith('default-pool')
        MARKERS.plainLoader == 'request-1'
        THREADS.listLoader.startsWith('loader-pool')
    }

    void "none as the data-loader-executor runs the loaders without the annotation inline"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.data-loader-executor': 'none'])

        when:
        def result = invoke('{ plain(key: "a") list(key: "b") }')

        then:
        result.errors.isEmpty()
        !THREADS.plainLoader.startsWith('default-pool')
        THREADS.listLoader.startsWith('loader-pool')
    }

    void "a batch function that returns a pending stage does not hold the thread of the executor"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        gate = new CompletableFuture<>()
        asyncStarted = new CountDownLatch(1)
        ExecutorService pool = applicationContext.getBean(ExecutorService, Qualifiers.byName('loader-pool'))

        when:
        def future = invokeAsync('{ async(key: "a") }').toFuture()
        assert asyncStarted.await(5, TimeUnit.SECONDS)

        then: 'the one thread of the pool is free while the stage is pending'
        pool.submit({ 'free' } as Callable).get(5, TimeUnit.SECONDS) == 'free'
        !future.isDone()

        when:
        CompletableFuture.runAsync { gate.complete(['async:a']) }
        def result = future.get(5, TimeUnit.SECONDS)

        then:
        result.errors.isEmpty()
        result.data.async == 'async:a'
    }

    void "a batch that the executor rejects fails the field with an error and does not hang"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('{ rejected(key: "a") plain(key: "b") }')

        then:
        result.data.rejected == null
        result.data.plain == 'plain:b'
        result.errors.size() == 1
        result.errors[0].path == ['rejected']
    }

    void "a shared cache hit stays inline and only the batch call hops"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.shared-data-loaders.shared-loader.scope'   : 'global',
                                              'micronaut.graphql.tools.execution.shared-data-loaders.shared-loader.max-size': 10])
        ProbePool pool = applicationContext.getBean(ProbePool)

        when:
        def first = invoke('{ shared(key: "a") }')

        then:
        first.errors.isEmpty()
        first.data.shared == 'shared:a'
        pool.tasks.get() == 1
        BATCHES.get() == 1

        when:
        def second = invoke('{ shared(key: "a") }')

        then:
        second.data.shared == 'shared:a'
        pool.tasks.get() == 1
        BATCHES.get() == 1
    }

    void "a batch function that throws fails the field with an error and does not hang"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('{ throwing(key: "a") plain(key: "b") }')

        then:
        result.data.throwing == null
        result.data.plain == 'plain:b'
        result.errors.size() == 1
        result.errors[0].path == ['throwing']
        THREADS.throwingLoader.startsWith('loader-pool')
    }

    void "the default executor runs every flavour of loader that has no annotation"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.data-loader-executor': 'default-pool'])

        when:
        def result = invokeWithMarker("{ ${field}(key: \"k\") }")

        then:
        result.errors.isEmpty()
        result.data[field] == "${loader}:k".toString()
        THREADS[loader].startsWith('default-pool')
        MARKERS[loader] == 'request-1'

        where:
        field                  | loader
        'defaultListContext'   | 'defaultListContextLoader'
        'defaultMapped'        | 'defaultMappedLoader'
        'defaultMappedContext' | 'defaultMappedContextLoader'
    }

    void "the owner of a shared batch that is cancelled while its batch is queued does not fail an execution that joined it"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.shared-data-loaders.shared-loader.scope'   : 'global',
                                              'micronaut.graphql.tools.execution.shared-data-loaders.shared-loader.max-size': 10])
        ProbePool pool = applicationContext.getBean(ProbePool)
        def release = new CountDownLatch(1)
        pool.execute { release.await() }
        JOINED = new CountDownLatch(1)

        when: 'the owner queues the batch behind the blocker, and another execution joins the load of the same key'
        def owner = invokeAsync('{ shared(key: "a") }').toFuture()
        awaitQueued(pool)
        def joiner = invokeAsync('{ shared(key: "a") }').toFuture()
        assert JOINED.await(5, TimeUnit.SECONDS)
        owner.cancel(true)
        release.countDown()
        def result = joiner.get(5, TimeUnit.SECONDS)

        then: 'the batch ran once, for both'
        result.errors.isEmpty()
        result.data.shared == 'shared:a'
        BATCHES.get() == 1
    }

    void "a queued batch of a cancelled execution is skipped"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)
        ProbePool pool = applicationContext.getBean(ProbePool)
        def release = new CountDownLatch(1)
        pool.execute { release.await() }

        when: 'the batch waits behind the blocker and the client goes away'
        def future = invokeAsync('{ probe(key: "a") }').toFuture()
        awaitQueued(pool)
        future.cancel(true)
        release.countDown()
        pool.submit { }.get(5, TimeUnit.SECONDS)

        then: 'the batch function did not run'
        BATCHES.get() == 0
        THREADS.isEmpty()
    }

    void "the timing of a batch observes the batch function on the executor"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = invoke('{ list(key: "a") }')

        then:
        result.errors.isEmpty()
        OBSERVED.listLoader.startsWith('loader-pool')
    }

    void "an @ExecuteOn on the load method of a loader is not read: the batch function runs inline"() {
        given:
        startContext(SCHEMA, METHOD, CONFIG)

        when:
        def result = invoke('{ methodLevel(key: "a") }')

        then:
        result.errors.isEmpty()
        result.data.methodLevel == 'methodLevelLoader:a'
        !THREADS.methodLevelLoader.startsWith('loader-pool')
    }

    void "an @ExecuteOn that names no executor fails the startup with unknown-executor and names the loader"() {
        when:
        startContext(SCHEMA, UNKNOWN, ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(BeanInstantiationException)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.UNKNOWN_EXECUTOR
        cause.message.startsWith('[unknown-executor] ')
        cause.message.contains('unknownExecutorLoader')
        cause.message.contains('@ExecuteOn("nowhere")')
        cause.message.contains('The executor beans are:')
        cause.message.contains('micronaut.executors')
    }

    void "@ExecuteOn scheduled on a loader fails the startup with unknown-executor"() {
        when:
        startContext(SCHEMA, SCHEDULED, ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(BeanInstantiationException)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.UNKNOWN_EXECUTOR
        cause.message.contains('scheduledLoader')
        cause.message.contains('scheduled')
    }

    void "a data-loader-executor that names no executor fails the startup and names the key"() {
        when:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.eager-init'                      : true,
                                              'micronaut.graphql.tools.execution.data-loader-executor': 'nowhere'])

        then:
        def e = thrown(BeanInstantiationException)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.UNKNOWN_EXECUTOR
        cause.message.startsWith('[unknown-executor] ')
        cause.message.contains('micronaut.graphql.tools.execution.data-loader-executor')
        cause.message.contains("'nowhere'")
        cause.message.contains('applies to every batch loader without @ExecuteOn')
    }

    private static void awaitQueued(ProbePool pool) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (pool.queue.isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(5)
        }
        assert !pool.queue.isEmpty()
    }

    private static Throwable causeOfType(Throwable e, Class<? extends Throwable> type) {
        for (Throwable cause = e; cause != null; cause = cause.cause) {
            if (type.isInstance(cause)) {
                return cause
            }
        }
        throw new AssertionError("No cause of type ${type.simpleName} in ${e}")
    }

    /** A one-thread executor that counts the tasks it is given and exposes its queue. */
    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @Named('probe-pool')
    static class ProbePool extends ThreadPoolExecutor {
        final AtomicInteger tasks = new AtomicInteger()

        ProbePool() {
            super(1, 1, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), { task -> new Thread(task, 'probe-pool-thread') })
        }

        @Override
        void execute(Runnable command) {
            tasks.incrementAndGet()
            super.execute(command)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @Named('rejecting-pool')
    static class RejectingPool extends ThreadPoolExecutor {
        RejectingPool() {
            super(1, 1, 10, TimeUnit.SECONDS, new SynchronousQueue<>())
        }

        @Override
        void execute(Runnable command) {
            throw new RejectedExecutionException('full')
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class JoinListener implements GraphQLSharedLoaderListener {
        @Override
        void lookup(String loader, int hits, int coalesced, int misses) {
            if (coalesced > 0 && JOINED != null) {
                JOINED.countDown()
            }
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class Observer implements BatchObserver {
        @Override
        BatchObserver.Handle forLoader(String loader) {
            new BatchObserver.Handle() {
                @Override
                <T> CompletionStage<T> observe(Supplier<CompletionStage<T>> batch) {
                    OBSERVED[loader] = Thread.currentThread().name
                    batch.get()
                }
            }
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class PlainLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            seen('plainLoader')
            CompletableFuture.completedFuture(keys.collect { 'plain:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('loader-pool')
    static class ListLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            seen('listLoader')
            CompletableFuture.completedFuture(keys.collect { 'listLoader:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('loader-pool')
    static class ListContextLoader implements BatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys, BatchLoaderEnvironment environment) {
            seen('listContextLoader')
            CONTEXTS.listContextLoader = environment.context instanceof GraphQLContext
            CompletableFuture.completedFuture(keys.collect { 'listContextLoader:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('loader-pool')
    static class MappedLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            seen('mappedLoader')
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'mappedLoader:' + it] })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('loader-pool')
    static class MappedContextLoader implements MappedBatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys, BatchLoaderEnvironment environment) {
            seen('mappedContextLoader')
            CONTEXTS.mappedContextLoader = environment.context instanceof GraphQLContext
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'mappedContextLoader:' + it] })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('loader-pool')
    static class AsyncLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            asyncStarted.countDown()
            gate
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('probe-pool')
    static class ProbeLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            seen('probeLoader')
            BATCHES.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { 'probe:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('probe-pool')
    static class SharedLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            BATCHES.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { 'shared:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('rejecting-pool')
    static class RejectedLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys.collect { 'rejected:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class DefaultListContextLoader implements BatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys, BatchLoaderEnvironment environment) {
            seen('defaultListContextLoader')
            CompletableFuture.completedFuture(keys.collect { 'defaultListContextLoader:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class DefaultMappedLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            seen('defaultMappedLoader')
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'defaultMappedLoader:' + it] })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    static class DefaultMappedContextLoader implements MappedBatchLoaderWithContext<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys, BatchLoaderEnvironment environment) {
            seen('defaultMappedContextLoader')
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'defaultMappedContextLoader:' + it] })
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @ExecuteOn('loader-pool')
    static class ThrowingLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            seen('throwingLoader')
            throw new IllegalStateException('batch failed on purpose')
        }
    }

    @Requires(property = 'spec.name', pattern = METHOD)
    @Singleton
    static class MethodLevelLoader implements BatchLoader<String, String> {
        @Override
        @ExecuteOn('loader-pool')
        CompletionStage<List<String>> load(List<String> keys) {
            seen('methodLevelLoader')
            CompletableFuture.completedFuture(keys.collect { 'methodLevelLoader:' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = UNKNOWN)
    @Singleton
    @ExecuteOn('nowhere')
    static class UnknownExecutorLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys)
        }
    }

    @Requires(property = 'spec.name', pattern = SCHEDULED)
    @Singleton
    @ExecuteOn('scheduled')
    static class ScheduledLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys)
        }
    }

    @Requires(property = 'spec.name', pattern = ALL)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<String> plain(String key, DataFetchingEnvironment env) { load(env, 'plainLoader', key) }

        CompletionStage<String> list(String key, DataFetchingEnvironment env) { load(env, 'listLoader', key) }

        CompletionStage<String> listContext(String key, DataFetchingEnvironment env) { load(env, 'listContextLoader', key) }

        CompletionStage<String> mapped(String key, DataFetchingEnvironment env) { load(env, 'mappedLoader', key) }

        CompletionStage<String> mappedContext(String key, DataFetchingEnvironment env) { load(env, 'mappedContextLoader', key) }

        CompletionStage<String> async(String key, DataFetchingEnvironment env) { load(env, 'asyncLoader', key) }

        CompletionStage<String> probe(String key, DataFetchingEnvironment env) { load(env, 'probeLoader', key) }

        CompletionStage<String> shared(String key, DataFetchingEnvironment env) { load(env, 'sharedLoader', key) }

        CompletionStage<String> rejected(String key, DataFetchingEnvironment env) { load(env, 'rejectedLoader', key) }

        CompletionStage<String> throwing(String key, DataFetchingEnvironment env) { load(env, 'throwingLoader', key) }

        CompletionStage<String> defaultListContext(String key, DataFetchingEnvironment env) { load(env, 'defaultListContextLoader', key) }

        CompletionStage<String> defaultMapped(String key, DataFetchingEnvironment env) { load(env, 'defaultMappedLoader', key) }

        CompletionStage<String> defaultMappedContext(String key, DataFetchingEnvironment env) { load(env, 'defaultMappedContextLoader', key) }

        CompletionStage<String> methodLevel(String key, DataFetchingEnvironment env) { load(env, 'methodLevelLoader', key) }

        private static CompletionStage<String> load(DataFetchingEnvironment env, String loader, String key) {
            env.<DataLoader<String, String>> getDataLoader(loader).load(key)
        }
    }

}
