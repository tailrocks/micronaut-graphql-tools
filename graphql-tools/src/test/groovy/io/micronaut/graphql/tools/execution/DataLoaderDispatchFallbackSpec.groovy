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
import graphql.execution.AbortExecutionException
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters
import graphql.schema.DataFetchingEnvironment
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.context.annotation.Requires
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.execution.ExecutionState
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutScheduler
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import org.dataloader.BatchLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderOptions
import org.dataloader.DataLoaderRegistry
import org.intellij.lang.annotations.Language
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.Callable
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * The opt-in dispatch fallback ({@code micronaut.graphql.tools.execution.data-loader-dispatch-fallback}): a load that a
 * continuation queues after graphql-java dispatched its level is never dispatched by graphql-java before 25, and the
 * timer of the option dispatches it. The timer exists only when the option is set and the execution has loaders, and it
 * stops with the execution.
 */
class DataLoaderDispatchFallbackSpec extends AbstractSpec {

    static final String SPEC = 'DataLoaderDispatchFallbackSpec'
    static final String NO_LOADERS = SPEC + '.noLoaders'
    static final String CONTRIBUTED = SPEC + '.contributed'
    static final String STRATEGY = SPEC + '.strategy'
    static final String UNBATCHED = SPEC + '.unbatched'
    static final String KEY = 'micronaut.graphql.tools.execution.data-loader-dispatch-fallback'
    static final String PERIOD_KEY = KEY + '-period'

    /** What each batch function of the loader saw: its keys, the marker of the propagated context and the thread. */
    static final List<Map> BATCHES = new CopyOnWriteArrayList<>()
    static volatile CompletableFuture<String> gate
    /** The load function of the unbatched loader counts this down when it starts, and then waits for {@link #release}. */
    static volatile CountDownLatch entered
    static volatile CountDownLatch release
    static final String CONTRIBUTED_TWICE = SPEC + '.applicationTimer'
    /** The registries that the contributor of {@link #CONTRIBUTED_TWICE} hands to the timer of the application. */
    static final List<DataLoaderRegistry> REGISTRIES = new CopyOnWriteArrayList<>()
    /** The state of the last operation that fetched {@code gated}. */
    static volatile ExecutionState operation
    static final CountingExecutor COUNTING = new CountingExecutor()
    /** The context key of the graphql-java 25 strategy that the contributor of {@link #STRATEGY} enables; a line before 25 ignores it. */
    static volatile String strategyKey

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  once(key: String!): String
  twice(key: String!): String
  thrice(key: String!): String
  blocked(key: String!): String
  busy(key: String!): String
  gated: String
  held: String
}

type Subscription {
  watched: String
}
"""

    @Language('GraphQL')
    static final String NO_LOADERS_SCHEMA = """
schema {
  query: Query
}

type Query {
  gated: String
}
"""

    record Marker(String id) implements PropagatedContextElement {
    }

    void setup() {
        COUNTING.count.set(0)
        BATCHES.clear()
        REGISTRIES.clear()
        operation = null
        gate = new CompletableFuture<>()
        entered = new CountDownLatch(1)
        release = new CountDownLatch(1)
    }

    private static Map<String, Object> seen(List<String> keys) {
        [keys  : new ArrayList<String>(keys),
         marker: PropagatedContext.getOrEmpty().find(Marker).map { it.id() }.orElse('none'),
         thread: Thread.currentThread().name]
    }

    private ExecutionResult invokeWithMarker(String query) {
        def scope = PropagatedContext.getOrEmpty().plus(new Marker('request-1')).propagate()
        try {
            return invoke(query)
        } finally {
            scope.close()
        }
    }

    private int queued() {
        applicationContext.getBean(TimeoutScheduler).queue.size()
    }

    void "without the option a load that a continuation queues after the level dispatched never completes, and the timeout answers"() {
        given:
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.timeout': '1s'])

        when:
        ExecutionResult result = invoke('{ twice(key: "a") }')

        then:
        result.data == null
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        and: 'the cancellation after the answer lets graphql-java dispatch what is queued: wait for it, or it lands in the next test'
        new PollingConditions(timeout: 10).eventually { assert BATCHES*.keys == [['a'], ['a/1']] }
    }

    void "with the option the load that a continuation queues is dispatched and the operation completes"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '50ms', 'micronaut.graphql.tools.execution.timeout': '10s'])

        when:
        ExecutionResult result = invoke('{ twice(key: "a") }')

        then:
        result.errors.isEmpty()
        result.data == [twice: 'a/1/2']
        BATCHES*.keys == [['a'], ['a/1']]
    }

    void "with after-resolvers = #after, #during batches run while a root resolver still works on the thread"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '50ms', (KEY + '-after-resolvers'): after])

        when: 'the resolver queues a load and goes on working, and answers with the batches it saw'
        ExecutionResult result = invoke('{ busy(key: "a") }')

        then:
        result.data == [busy: during]

        where:
        after | during
        true  | '0'
        false | '1'
    }

    void "the period defaults to the delay: the timer dispatches again until the loads that the continuations queue are done"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '50ms'])

        when: 'the second and the third load each need a dispatch of their own'
        ExecutionResult result = invoke('{ thrice(key: "a") }')

        then:
        result.errors.isEmpty()
        result.data == [thrice: 'a/1/2/3']
    }

    void "the period sets the interval after the first dispatch"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '50ms', (PERIOD_KEY): '1h', 'micronaut.graphql.tools.execution.timeout': '1s'])

        when: 'the first dispatch comes after the delay, the next one an hour later'
        ExecutionResult second = invoke('{ twice(key: "a") }')
        ExecutionResult third = invoke('{ thrice(key: "a") }')

        then:
        second.data == [twice: 'a/1/2']
        third.errors*.extensions.code == ['EXECUTION_TIMEOUT']
    }

    void "a query that graphql-java dispatches completely is not delayed by the option"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h'])

        when:
        long started = System.nanoTime()
        ExecutionResult result = invoke('{ once(key: "a") }')

        then:
        result.data == [once: 'a/1']
        Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(5)
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the batch function of a fallback dispatch runs on the executor of the operation with the propagated context"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '50ms'])

        when:
        ExecutionResult result = invokeWithMarker('{ twice(key: "a") }')

        then:
        result.data == [twice: 'a/1/2']
        BATCHES.size() == 2
        BATCHES*.marker == ['request-1', 'request-1']
        !BATCHES[1].thread.startsWith('graphql-tools-timeout')
    }

    void "the fallback dispatches on a thread of its own when the operations run on the calling thread, still with the context"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '50ms', 'micronaut.graphql.tools.execution.executor': 'none'])

        when:
        ExecutionResult result = invokeWithMarker('{ twice(key: "a") }')

        then:
        result.data == [twice: 'a/1/2']
        BATCHES[1].marker == 'request-1'
        BATCHES[1].thread == 'graphql-tools-dispatch-fallback'
    }

    void "without the option no timer is scheduled for an execution with loaders"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        Thread.sleep(200)

        then:
        queued() == 0

        cleanup:
        gate.complete('done')
        pending.get(10, TimeUnit.SECONDS)
    }

    void "with the option one timer is scheduled for an execution with loaders, and it is gone when the execution completes"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        new PollingConditions(timeout: 10).eventually { assert queued() == 1 }
        gate.complete('done')

        then:
        pending.get(10, TimeUnit.SECONDS).data == [gated: 'done']
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the timer is gone when the operation times out"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h', 'micronaut.graphql.tools.execution.timeout': '2s'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()

        then: 'the timer of the timeout and the timer of the fallback'
        new PollingConditions(timeout: 10).eventually { assert queued() == 2 }

        when:
        ExecutionResult result = pending.get(10, TimeUnit.SECONDS)

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the timer stays for a mutation that goes on after its client was answered, and is gone when it ends"() {
        given:
        def writing = SCHEMA.replace('  query: Query\n', '  query: Query\n  mutation: Mutation\n') + 'type Mutation { gatedWrite: String }'
        startContext(writing, SPEC, [(KEY): '50ms', 'micronaut.graphql.tools.execution.response-timeout': '200ms', 'spec.writes': true])

        when:
        ExecutionResult result = invoke('mutation { gatedWrite }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        queued() == 1

        when: 'a load that only the fallback dispatches, after the client has its answer'
        gate.complete('done')

        then:
        new PollingConditions(timeout: 10).eventually {
            assert BATCHES*.keys == [['done']]
            assert queued() == 0
        }
    }

    @Requires(property = 'spec.writes', value = 'true')
    @Singleton
    @GraphQLRootResolver
    static class Writes {
        CompletionStage<String> gatedWrite(DataFetchingEnvironment environment) {
            def loader = environment.getDataLoader('chainLoader')
            gate.thenCompose { String key -> loader.load(key) }
        }
    }

    void "the timer is gone when the subscriber cancels"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h'])

        when:
        def subscription = invokeAsync('{ gated }').subscribe()
        new PollingConditions(timeout: 10).eventually { assert queued() == 1 }
        subscription.dispose()

        then:
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the timer is gone when the execution fails"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        new PollingConditions(timeout: 10).eventually { assert queued() == 1 }
        gate.completeExceptionally(new IllegalStateException('boom'))

        then:
        pending.get(10, TimeUnit.SECONDS).errors.size() == 1
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the timer is gone once a subscription returns its publisher: events are not covered"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h'])

        when:
        ExecutionResult result = invoke('subscription { watched }')

        then: 'the publisher is returned, never completed, and the timer of the execution is already cancelled'
        result.getData() instanceof Publisher
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "a tick submits no dispatch while no loader has a queued key"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '20ms', 'micronaut.graphql.tools.execution.executor': 'counting'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        new PollingConditions(timeout: 10).eventually { assert COUNTING.count.get() >= 1 }
        Thread.sleep(100)
        int before = COUNTING.count.get()
        Thread.sleep(400)

        then: 'about twenty ticks ran and none of them reached the executor'
        COUNTING.count.get() == before

        cleanup:
        gate.complete('done')
        pending.get(10, TimeUnit.SECONDS)
    }

    void "an execution without loaders schedules no timer"() {
        given:
        startContext(NO_LOADERS_SCHEMA, NO_LOADERS, [(KEY): '1h'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        Thread.sleep(200)

        then:
        queued() == 0

        cleanup:
        gate.complete('done')
        pending.get(10, TimeUnit.SECONDS)
    }

    void "an execution whose loaders a contributor registered schedules the timer"() {
        given:
        startContext(SCHEMA, CONTRIBUTED, [(KEY): '1h'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        new PollingConditions(timeout: 10).eventually { assert queued() == 1 }
        gate.complete('done')

        then:
        pending.get(10, TimeUnit.SECONDS).data == [gated: 'done']
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the fallback leaves the graphql-java 25 strategies working when one of them is on: the operation completes (#key)"() {
        given:
        strategyKey = key
        startContext(SCHEMA, STRATEGY, [(KEY): '50ms'])

        when:
        ExecutionResult result = invoke('{ thrice(key: "a") }')

        then:
        result.errors.isEmpty()
        result.data == [thrice: 'a/1/2/3']

        where:
        key << ['__GJ_enable_data_loader_chaining', '__GJ_enable_data_loader_exhausted_dispatching']
    }

    void "a load function that blocks inside load delays no timeout of another request while the fallback is on"() {
        given: 'a loader without batching runs its load function inside load, which holds the monitor of the loader on java-dataloader 3'
        startContext(SCHEMA, UNBATCHED, [(KEY): '20ms', 'micronaut.graphql.tools.execution.timeout': '500ms'])

        when: 'one request blocks in that function and the timer ticks of the fallback find the loader locked'
        def blocked = invokeAsync('{ blocked(key: "a") }').toFuture()
        assert entered.await(10, TimeUnit.SECONDS)
        Thread.sleep(300)

        and: 'another request, which has nothing to do with it, runs into its timeout'
        long started = System.nanoTime()
        def other = invokeAsync('{ gated }').toFuture()
        ExecutionResult result = other.get(5, TimeUnit.SECONDS)

        then: 'the timeout answers on time, not after the blocked function returns'
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(3)

        cleanup:
        release.countDown()
        blocked?.get(10, TimeUnit.SECONDS)
    }

    void "the fallback still dispatches the chained load of an execution while every thread of the scheduler pool is busy"() {
        given: 'blocked checks, or any other work, hold all 64 threads of the shared pool, which then rejects every task'
        startContext(SCHEMA, SPEC, [(KEY): '20ms'])
        def pool = applicationContext.getBean(TimeoutScheduler).blocking()
        int size = 64
        def parked = new CountDownLatch(size)
        def freed = new CountDownLatch(1)
        size.times {
            pool.execute {
                parked.countDown()
                freed.await()
            }
        }
        assert parked.await(10, TimeUnit.SECONDS)
        assert (pool as ThreadPoolExecutor).activeCount == size

        when: 'another execution chains a second load, which only the fallback dispatches'
        def pending = invokeAsync('{ twice(key: "a") }').toFuture()
        ExecutionResult result = pending.get(5, TimeUnit.SECONDS)

        then: 'its checks do not depend on the full pool'
        result.errors.isEmpty()
        result.data == [twice: 'a/1/2']

        cleanup:
        freed.countDown()
    }

    void "blocked checks fill the pool of the checks and no other: the timeouts of other operations still answer"() {
        given: 'operations on platform threads: a load that blocks holds a monitor, which on JDK 21 keeps the carrier of a virtual thread'
        entered = new CountDownLatch(24)
        // only java-dataloader 3 holds the monitor of a loader while it loads, so only there does a check block on it
        boolean checksBlock = !DataLoaderOptions.newOptions().setBatchingEnabled(false).respondsTo('build')
        startContext(SCHEMA, UNBATCHED, [(KEY): '20ms', 'micronaut.graphql.tools.execution.timeout': '500ms',
                                         'micronaut.graphql.tools.execution.executor': 'io'])
        def scheduler = applicationContext.getBean(TimeoutScheduler)
        def callers = Executors.newFixedThreadPool(24)

        when: 'more executions than the pool of the checks has threads block inside load'
        def blocked = (1..24).collect { callers.submit({ invokeAsync('{ blocked(key: "a") }').toFuture() } as Callable) }
        def operations = blocked*.get(10, TimeUnit.SECONDS)
        assert entered.await(10, TimeUnit.SECONDS)

        then: 'blocked checks hold every thread of their pool, and none of the pool of the timeouts'
        new PollingConditions(timeout: 10).eventually {
            assert !checksBlock || (scheduler.checks() as ThreadPoolExecutor).activeCount == 16
        }
        (scheduler.blocking() as ThreadPoolExecutor).activeCount == 0

        when: 'every one of them, and one more operation, reaches its timeout'
        long started = System.nanoTime()
        ExecutionResult other = invokeAsync('{ gated }').toFuture().get(5, TimeUnit.SECONDS)
        def results = operations.collect { it.get(5, TimeUnit.SECONDS) }

        then:
        other.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        results.every { it.errors*.extensions.code == ['EXECUTION_TIMEOUT'] }
        Duration.ofNanos(System.nanoTime() - started) < Duration.ofSeconds(3)

        cleanup:
        release.countDown()
        callers?.shutdownNow()
    }

    void "the timer is gone when the client disconnects"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        new PollingConditions(timeout: 10).eventually { assert queued() == 1 && operation != null }
        operation.cancel()

        then:
        pending.get(10, TimeUnit.SECONDS).errors*.message == ['The execution was cancelled']
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "the tick ends the timer of a cancelled execution whose result stays open"() {
        given: 'no execution timeout, and a method on its own thread that does not return'
        startContext(SCHEMA, SPEC, [(KEY): '200ms'])

        when:
        def pending = invokeAsync('{ gated held }').toFuture()
        new PollingConditions(timeout: 10).eventually { assert operation != null && queued() == 1 }
        operation.cancel()

        then:
        new PollingConditions(timeout: 10, initialDelay: 0.5).eventually { assert queued() == 0 }
        !pending.isDone()

        cleanup:
        release.countDown()
    }

    void "a check waits when the threads of the pool are busy, and no tick is lost"() {
        given: 'a period that gives each execution one tick only'
        startContext(SCHEMA, SPEC, [(KEY): '50ms', (PERIOD_KEY): '1h'])
        def checks = applicationContext.getBean(TimeoutScheduler).checks() as ThreadPoolExecutor
        def held = new CountDownLatch(1)
        def busy = new CountDownLatch(16)
        16.times {
            checks.execute {
                busy.countDown()
                held.await()
            }
        }
        assert busy.await(10, TimeUnit.SECONDS)

        when:
        def pending = (1..200).collect { invokeAsync('{ twice(key: "a") }').toFuture() }

        then: 'the check of every execution waits for a thread, and every execution has queued the load that only a check dispatches'
        // a check can be queued before its execution got that far on a slow machine; run then, it is the only one and finds nothing
        new PollingConditions(timeout: 30).eventually {
            assert checks.queue.size() == 200
            assert BATCHES.size() == 200
        }

        when:
        held.countDown()
        def results = pending.collect { it.get(10, TimeUnit.SECONDS) }

        then:
        results.every { it.errors.isEmpty() && it.data.twice.startsWith('a/') }

        cleanup:
        held?.countDown()
    }

    void "the timer is gone when an instrumentation aborts the execution as it begins"() {
        given:
        startContext(SCHEMA, SPEC, [(KEY): '1h', 'spec.abort': true])

        when:
        ExecutionResult result = invoke('{ gated }')

        then:
        result.errors*.message == ['aborted']
        new PollingConditions(timeout: 10).eventually { assert queued() == 0 }
    }

    void "a timer of the application that dispatches the same registries breaks nothing and loads no key twice"() {
        given: 'the application dispatches every registry every 5 ms, and so does the fallback'
        startContext(SCHEMA, CONTRIBUTED_TWICE, [(KEY): '5ms', (PERIOD_KEY): '5ms', 'micronaut.graphql.tools.execution.timeout': '30s'])
        def registries = REGISTRIES
        def application = Executors.newSingleThreadScheduledExecutor()
        application.scheduleWithFixedDelay({ registries.each { it.dispatchAll() } }, 5, 5, TimeUnit.MILLISECONDS)

        when:
        def pending = (1..200).collect { invokeAsync("{ thrice(key: \"k$it\") }").toFuture() }
        def results = pending.collect { it.get(60, TimeUnit.SECONDS) }

        then:
        results.every { it.errors.isEmpty() }
        results.every { it.data.thrice.count('/') == 3 }
        BATCHES*.keys.flatten().size() == 600
        BATCHES*.keys.flatten().toSet().size() == 600

        cleanup:
        application?.shutdownNow()
    }

    void "a delay or a period that is not positive fails the startup"() {
        when:
        startContext(SCHEMA, SPEC, config)
        getGraphQLBean()
        applicationContext.getBean(GraphQLInvocation)

        then:
        def e = thrown(Exception)
        generateMessage(e).contains('data-loader-dispatch-fallback')

        where:
        config << [[(KEY): '0s'], [(KEY): '50ms', (PERIOD_KEY): '0s'], [(KEY): '-1s']]
    }

    void "a period without a delay is ignored"() {
        given:
        startContext(SCHEMA, SPEC, [(PERIOD_KEY): '50ms'])

        when:
        def pending = invokeAsync('{ gated }').toFuture()
        Thread.sleep(200)

        then:
        queued() == 0

        cleanup:
        gate.complete('done')
        pending.get(10, TimeUnit.SECONDS)
    }

    private static String generateMessage(Throwable e) {
        StringBuilder message = new StringBuilder()
        for (Throwable t = e; t != null; t = t.cause) {
            message.append(t.message).append(' | ')
        }
        message.toString()
    }

    // ---- the resolvers and the beans

    @Requires(property = 'spec.name', pattern = 'DataLoaderDispatchFallbackSpec(\\.contributed|\\.strategy|\\.unbatched|\\.applicationTimer)?')
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<String> once(String key, DataFetchingEnvironment environment) {
            environment.getDataLoader('chainLoader').load(key)
        }

        CompletionStage<String> twice(String key, DataFetchingEnvironment environment) {
            def loader = environment.getDataLoader('chainLoader')
            loader.load(key).thenCompose { String first -> loader.load(first) }
        }

        CompletionStage<String> thrice(String key, DataFetchingEnvironment environment) {
            def loader = environment.getDataLoader('chainLoader')
            loader.load(key).thenCompose { String first -> loader.load(first) }.thenCompose { String second -> loader.load(second) }
        }

        CompletionStage<String> blocked(String key, DataFetchingEnvironment environment) {
            environment.getDataLoader('chainLoader').load(key)
        }

        CompletionStage<String> busy(String key, DataFetchingEnvironment environment) {
            def loaded = environment.getDataLoader('chainLoader').load(key)
            Thread.sleep(500)
            int during = BATCHES.size()
            loaded.thenApply { "$during".toString() }
        }

        CompletionStage<String> gated(DataFetchingEnvironment environment) {
            operation = ExecutionState.of(environment.graphQlContext)
            gate
        }

        // runs on a thread of its own and returns no stage, so a cancelled execution cannot end it
        @ExecuteOn(TaskExecutors.BLOCKING)
        String held() {
            release.await()
            'done'
        }

        Publisher<String> watched() {
            Flux.never()
        }
    }

    /** An executor that counts the tasks it is given. */
    static class CountingExecutor extends AbstractExecutorService {
        final AtomicInteger count = new AtomicInteger()
        private final ExecutorService delegate = Executors.newCachedThreadPool { Runnable r -> new Thread(r, 'counting').tap { daemon = true } }

        @Override
        void execute(Runnable command) {
            count.incrementAndGet()
            delegate.execute(command)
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
            false
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Factory
    static class CountingExecutors {
        @Bean
        @Singleton
        @Named('counting')
        ExecutorService counting() {
            COUNTING
        }
    }

    @Requires(property = 'spec.name', value = NO_LOADERS)
    @Singleton
    @GraphQLRootResolver
    static class NoLoadersQuery {
        CompletionStage<String> gated() {
            gate
        }
    }

    @Requires(property = 'spec.name', pattern = 'DataLoaderDispatchFallbackSpec(\\.strategy|\\.applicationTimer)?')
    @Singleton
    static class ChainLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            Map seen = seen(keys)
            BATCHES << seen
            int number = BATCHES.size()
            CompletableFuture.completedFuture(keys.collect { it + '/' + number })
        }
    }

    @Requires(property = 'spec.name', value = CONTRIBUTED)
    @Singleton
    static class RegisteringContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            request.executionInput.dataLoaderRegistry.register('chainLoader', DataLoaderFactory.newDataLoader({ List<String> keys ->
                CompletableFuture.completedFuture(keys)
            } as BatchLoader<String, String>))
        }
    }

    @Requires(property = 'spec.name', value = UNBATCHED)
    @Singleton
    static class UnbatchedContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            def options = DataLoaderOptions.newOptions().setBatchingEnabled(false)
            // java-dataloader 5 and later return a builder from both calls
            options = options.respondsTo('build') ? options.build() : options
            request.executionInput.dataLoaderRegistry.register('chainLoader', DataLoaderFactory.newDataLoader({ List<String> keys ->
                entered.countDown()
                release.await()
                CompletableFuture.completedFuture(keys)
            } as BatchLoader<String, String>, options))
        }
    }

    @Requires(property = 'spec.name', value = STRATEGY)
    @Singleton
    static class StrategyContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            context.put(strategyKey, true)
        }
    }

    @Requires(property = 'spec.name', value = CONTRIBUTED_TWICE)
    @Singleton
    static class CapturingContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            REGISTRIES << request.executionInput.dataLoaderRegistry
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.abort')
    @Singleton
    static class AbortingInstrumentation extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<ExecutionResult> beginExecution(InstrumentationExecutionParameters parameters, InstrumentationState state) {
            throw new AbortExecutionException('aborted')
        }
    }
}
