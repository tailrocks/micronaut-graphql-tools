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

import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Prototype
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * After an operation timed out or its client went away, no resolver method that has not started yet starts: not an
 * asynchronous one and not a synchronous one. The cases over a socket, with {@code @ExecuteOn} and an operation that
 * waits for its executor, are in the Groovy example suite.
 */
class NoFieldAfterCancelSpec extends AbstractSpec {

    static final String SPEC_NAME = 'NoFieldAfterCancelSpec'

    static final List<String> CALLS = new CopyOnWriteArrayList<>()
    static volatile CompletableFuture<String> PENDING
    static volatile CountDownLatch GATE
    static volatile HeldExecutor HELD
    static volatile boolean HOLD_CONSTRUCTOR

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
}

type Query {
  blocking: String
  hello: String
  perCall: String
}

type Mutation {
  pendingWrite: String
  blockingWrite: String
  asyncWrite: String
  syncWrite: String
}
"""

    void setup() {
        CALLS.clear()
        PENDING = new CompletableFuture<>()
        GATE = new CountDownLatch(1)
        HELD = new HeldExecutor()
        HOLD_CONSTRUCTOR = false
    }

    void cleanup() {
        GATE.countDown()
    }

    private void start(Map config = [:]) {
        startContext(SCHEMA, SPEC_NAME, config)
    }

    void "a client that leaves stops the mutation fields after the pending one"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'none')

        when:
        def subscription = invokeAsync('mutation { pendingWrite asyncWrite syncWrite }').subscribe()
        subscription.dispose()

        then:
        CALLS == ['pendingWrite']
    }

    void "a timeout stops the mutation fields after the pending one"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'held', 'micronaut.graphql.tools.execution.timeout': '200ms',
                'spec.held': 'true')

        when:
        def future = invokeAsync('mutation { pendingWrite asyncWrite syncWrite }').toFuture()
        HELD.take().run()
        def completion = HELD.take()
        def cancellation = HELD.take()
        completion.run()
        cancellation.run()

        then:
        future.get(5, TimeUnit.SECONDS).errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        CALLS == ['pendingWrite']
    }

    void "a timeout stops the mutation fields after a blocking one that is still running"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'held', 'micronaut.graphql.tools.execution.timeout': '200ms',
                'spec.held': 'true')

        when:
        def future = invokeAsync('mutation { blockingWrite asyncWrite syncWrite }').toFuture()
        def operation = new Thread(HELD.take())
        operation.start()
        HELD.take().run()
        HELD.take().run()
        GATE.countDown()
        operation.join(5000)

        then:
        !operation.alive
        future.get(5, TimeUnit.SECONDS).errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        CALLS == ['blockingWrite']
    }

    void "a connected client gets every field, in order"() {
        given:
        start()
        PENDING.complete('pending')
        GATE.countDown()

        when:
        def result = invoke('mutation { pendingWrite blockingWrite asyncWrite syncWrite }')

        then:
        result.errors.empty
        result.data == [pendingWrite: 'pending', blockingWrite: 'blocking', asyncWrite: 'async', syncWrite: 'sync']
        CALLS == ['pendingWrite', 'blockingWrite', 'asyncWrite', 'syncWrite']
    }

    void "the answer of a timeout has a code and a message, no path, no location and no data"() {
        given:
        start('micronaut.graphql.tools.execution.timeout': '300ms')

        when:
        def result = invoke('mutation { pendingWrite asyncWrite syncWrite }')

        then:
        result.toSpecification() == [errors: [[message   : 'The operation did not finish within PT0.3S and was cancelled.',
                                              locations : [],
                                              extensions: [code: 'EXECUTION_TIMEOUT', classification: 'DataFetchingException']]],
                                     data  : null]
    }

    void "a timeout stops the synchronous field of a query that follows a blocking one"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'held', 'micronaut.graphql.tools.execution.timeout': '200ms',
                'spec.held': 'true')

        when:
        def future = invokeAsync('{ blocking hello }').toFuture()
        def operation = new Thread(HELD.take())
        operation.start()
        HELD.take().run()
        HELD.take().run()
        GATE.countDown()
        operation.join(5000)

        then:
        !operation.alive
        future.get(5, TimeUnit.SECONDS).errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        CALLS == ['blocking']
    }

    void "a timeout stops a resolver method whose bean is still being made for the call"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'held', 'micronaut.graphql.tools.execution.timeout': '200ms',
                'spec.held': 'true')
        CALLS.clear()
        HOLD_CONSTRUCTOR = true

        when:
        def future = invokeAsync('{ perCall }').toFuture()
        def operation = new Thread(HELD.take())
        operation.start()
        HELD.take().run()
        HELD.take().run()
        GATE.countDown()
        operation.join(5000)

        then:
        !operation.alive
        future.get(5, TimeUnit.SECONDS).errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        CALLS == ['constructor']
    }

    void "a timeout that has passed makes no bean for the next resolver call"() {
        given:
        start('micronaut.graphql.tools.execution.executor': 'held', 'micronaut.graphql.tools.execution.timeout': '200ms',
                'spec.held': 'true')
        CALLS.clear()
        HOLD_CONSTRUCTOR = true

        when:
        def future = invokeAsync('{ blocking perCall }').toFuture()
        def operation = new Thread(HELD.take())
        operation.start()
        HELD.take().run()
        HELD.take().run()
        GATE.countDown()
        operation.join(5000)

        then:
        !operation.alive
        future.get(5, TimeUnit.SECONDS).errors[0].extensions.code == 'EXECUTION_TIMEOUT'
        CALLS == ['blocking']
    }

    /** Keeps every task until the test takes it, so that the test decides the order of the operation and the timeout. */
    static class HeldExecutor extends AbstractExecutorService {
        final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<>()

        Runnable take() {
            Runnable task = tasks.poll(5, TimeUnit.SECONDS)
            assert task != null: 'the executor of the operations got no task'
            task
        }

        @Override
        void execute(Runnable command) {
            tasks.add(command)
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
    @Factory
    static class Pools {
        @Bean
        @Singleton
        @Named('held')
        @Requires(property = 'spec.held')
        ExecutorService held() {
            HELD
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String hello() {
            CALLS << 'hello'
            'world'
        }

        String blocking() {
            CALLS << 'blocking'
            GATE.await()
            'blocking'
        }
    }

    @Prototype
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class PerCallQuery {
        PerCallQuery() {
            if (HOLD_CONSTRUCTOR) {
                CALLS << 'constructor'
                GATE.await()
            }
        }

        String perCall() {
            CALLS << 'perCall'
            'made for the call'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Mutation {
        CompletionStage<String> pendingWrite() {
            CALLS << 'pendingWrite'
            PENDING
        }

        String blockingWrite() {
            CALLS << 'blockingWrite'
            GATE.await()
            'blocking'
        }

        CompletionStage<String> asyncWrite() {
            CALLS << 'asyncWrite'
            CompletableFuture.completedFuture('async')
        }

        String syncWrite() {
            CALLS << 'syncWrite'
            'sync'
        }
    }
}
