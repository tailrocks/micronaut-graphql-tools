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
package io.micronaut.graphql.tools.opentelemetry

import graphql.ExecutionResult
import graphql.GraphQLContext
import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Nullable
import io.micronaut.core.annotation.Order
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.graphql.tools.internal.observer.RequestObserver
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics
import io.micronaut.inject.qualifiers.Qualifiers
import io.opentelemetry.api.trace.Span
import io.opentelemetry.context.Context
import jakarta.inject.Singleton

import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit

/**
 * An application observer that throws never fails the request and never starves the observers around it: the request span
 * ends, the request timer is recorded, and nothing stays installed on the thread that ran the operation.
 */
class ObserverIsolationSpec extends AbstractOpenTelemetrySpec {

    static final String SPEC = 'OpenTelemetryObserverIsolation'
    static final String THROWS_IN = 'ObserverIsolationThrowsIn'
    static final String POSITION = 'ObserverIsolationPosition'

    static final List<String> CALLS = new CopyOnWriteArrayList<>()

    void setup() {
        CALLS.clear()
    }

    void "an observer that throws in #phase #position the built-in ones leaves the request, its span and its timer intact"() {
        given:
        start(SPEC, [(THROWS_IN): phase, (POSITION): position], true)

        when:
        def result = run('query Hello { hello }', 'Hello')

        then:
        result.errors.isEmpty()
        result.<Map<String, Object>> getData() == [hello: 'world']
        finished()*.name == ['query']
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Hello', 'outcome', 'success').timer().count() == 1
        ['recorder-first', 'recorder-last'].every { label ->
            CALLS.findAll { it.startsWith(label + ' ') }*.split(' ')*.getAt(1) == ['start', 'operationStarted', 'dispatched', 'end']
        }
        Context.current() == Context.root()
        PropagatedContext.getOrEmpty().allElements.isEmpty()

        where:
        [position, phase] << [['before', 'after'], ['start', 'operationStarted', 'dispatched', 'end']].combinations()
    }

    void "an observer that throws in dispatched after an Error that follows the timeout leaves the others their call"() {
        given: 'two threads: one runs the operation, the other answers the timeout'
        OpenTelemetryFixtures.Query.release = new CountDownLatch(1)
        start(SPEC, [(THROWS_IN): 'dispatched', (POSITION): 'after',
                     'micronaut.executors.two.type': 'fixed', 'micronaut.executors.two.n-threads': 2,
                     'micronaut.graphql.tools.execution.executor': 'two', 'micronaut.graphql.tools.execution.timeout': '300ms'], true)
        def executor = context.getBean(ExecutorService, Qualifiers.byName('two'))

        when:
        def result = run('query Slow { heldThenOutOfMemory }', 'Slow')
        OpenTelemetryFixtures.Query.release.countDown()

        and: 'a task on each of the two threads, which waits for the other one, so the resolver has thrown'
        def both = new CyclicBarrier(2)
        def clean = (1..2).collect {
            executor.submit({ both.await(10, TimeUnit.SECONDS); !Span.current().spanContext.valid } as Callable)
        }*.get(20, TimeUnit.SECONDS)

        then:
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        clean == [true, true]
        ['recorder-first', 'recorder-last'].every { label -> CALLS.contains(label + ' dispatched') }
        finished().size() == 1
    }

    static class Recording implements RequestObserver {
        private final String label

        Recording(String label) {
            this.label = label
        }

        @Override
        Object start(GraphQLContext context) {
            CALLS << (label + ' start')
            label
        }

        @Override
        void operationStarted(Object token, GraphQLContext context, @Nullable String operationName, String operationType) {
            CALLS << (label + ' operationStarted')
        }

        @Override
        void dispatched(Object token) {
            CALLS << (label + ' dispatched')
        }

        @Override
        void end(Object token, @Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                 @Nullable Throwable failure, GraphQLContext context) {
            CALLS << (label + ' end')
        }
    }

    static class Throwing implements RequestObserver {
        private final String phase

        Throwing(String phase) {
            this.phase = phase
        }

        private void failIn(String step) {
            if (phase == step) {
                throw new IllegalStateException('observer failed in ' + step)
            }
        }

        @Override
        Object start(GraphQLContext context) {
            failIn('start')
            'thrower'
        }

        @Override
        void operationStarted(Object token, GraphQLContext context, @Nullable String operationName, String operationType) {
            failIn('operationStarted')
        }

        @Override
        void dispatched(Object token) {
            failIn('dispatched')
        }

        @Override
        void end(Object token, @Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                 @Nullable Throwable failure, GraphQLContext context) {
            failIn('end')
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Order(-500)
    static class RecorderFirst extends Recording {
        RecorderFirst() {
            super('recorder-first')
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Order(500)
    static class RecorderLast extends Recording {
        RecorderLast() {
            super('recorder-last')
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = POSITION, value = 'before')
    @Singleton
    @Order(-1000)
    static class ThrowerBefore extends Throwing {
        ThrowerBefore(@Property(name = THROWS_IN) String phase) {
            super(phase)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = POSITION, value = 'after')
    @Singleton
    @Order(1000)
    static class ThrowerAfter extends Throwing {
        ThrowerAfter(@Property(name = THROWS_IN) String phase) {
            super(phase)
        }
    }

}
