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
package io.micronaut.graphql.tools.client.internal

import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestObserver
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestOutcome
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpResponse
import org.reactivestreams.Subscription
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Consumer

class CallObservationSpec extends Specification {

    @Shared @AutoCleanup ApplicationContext context
    @Shared GraphQLCodec codec

    void setupSpec() {
        context = ApplicationContext.run()
        codec = context.getBean(GraphQLCodec)
    }

    void "a response ends one call with its GraphQL outcome"() {
        given:
        def observer = new RecordingObserver()
        def call = call(observer)
        call.onSubscribe(new TestSubscription())

        when:
        call.onNext(response('{"data":{"a":1}}'))
        call.onError(new IllegalStateException('late signal'))
        call.onComplete()

        then:
        call.resultFuture().get(1, TimeUnit.SECONDS).data() == [a: 1]
        observer.startedNames == ['Lookup']
        observer.startedTypes == [OperationType.QUERY]
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
        observer.endedTokens[0].is(observer.startedTokens[0])
    }

    void "a GraphQL error response is an error outcome even when its envelope is returned"() {
        given:
        def observer = new RecordingObserver()
        def call = call(observer)

        when:
        call.onNext(response('{"errors":[{"message":"failed"}]}'))

        then:
        call.resultFuture().get(1, TimeUnit.SECONDS).errors()*.message() == ['failed']
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "a session header callback still runs with client observers"() {
        given:
        def observer = new RecordingObserver()
        def callbackCalls = new AtomicInteger()
        Consumer<HttpHeaders> headerObserver = { callbackCalls.incrementAndGet() }
        def call = observedCall([observer], headerObserver)

        when:
        call.onNext(response('{"data":{"a":1}}'))

        then:
        call.resultFuture().get(1, TimeUnit.SECONDS).data() == [a: 1]
        callbackCalls.get() == 1
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
    }

    void "an empty exchange ends as an error"() {
        given:
        def observer = new RecordingObserver()
        def call = call(observer)

        when:
        call.onComplete()

        then:
        call.resultFuture().isCompletedExceptionally()
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "a transport failure ends as an error"() {
        given:
        def observer = new RecordingObserver()
        def call = call(observer)

        when:
        call.onError(new IllegalStateException('connection failed'))

        then:
        call.resultFuture().isCompletedExceptionally()
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "a cancellation before subscription ends once and cancels a late subscription"() {
        given:
        def observer = new RecordingObserver()
        def call = call(observer)
        def subscription = new TestSubscription()

        when:
        def cancelled = call.resultFuture().cancel(true)
        call.onSubscribe(subscription)
        call.onNext(response('{"data":{"a":1}}'))

        then:
        cancelled
        subscription.cancelled
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "cancellation racing a response ends the call once"() {
        given:
        def observer = new RecordingObserver()
        def call = call(observer)
        def ready = new CountDownLatch(2)
        def start = new CountDownLatch(1)

        when:
        def responseThread = Thread.start {
            ready.countDown()
            start.await()
            call.onNext(response('{"data":{"a":1}}'))
        }
        def cancelThread = Thread.start {
            ready.countDown()
            start.await()
            call.resultFuture().cancel(true)
        }
        assert ready.await(5, TimeUnit.SECONDS)
        start.countDown()
        responseThread.join()
        cancelThread.join()

        then:
        call.resultFuture().isDone()
        observer.outcomes.size() == 1
        observer.outcomes[0] in [ClientRequestOutcome.SUCCESS, ClientRequestOutcome.ERROR]
    }

    void "a broken observer cannot fail a call or skip the remaining observers"() {
        given:
        def failedStart = new FailingObserver(true, false)
        def failedEnd = new FailingObserver(false, true)
        def recording = new RecordingObserver()
        def call = call([failedStart, failedEnd, recording])

        when:
        call.onNext(response('{"data":{"a":1}}'))

        then:
        call.resultFuture().get(1, TimeUnit.SECONDS).data() == [a: 1]
        failedStart.endCalls == 0
        failedEnd.endCalls == 1
        recording.outcomes == [ClientRequestOutcome.SUCCESS]
    }

    void "an observer end exception cannot prevent cancellation"() {
        given:
        def failedEnd = new FailingObserver(false, true)
        def recording = new RecordingObserver()
        def call = call([failedEnd, recording])

        when:
        def cancelled = call.resultFuture().cancel(true)

        then:
        cancelled
        call.resultFuture().isCancelled()
        failedEnd.endCalls == 1
        recording.outcomes == [ClientRequestOutcome.ERROR]
    }

    private ObservedCall<?> call(RecordingObserver observer) {
        observedCall([observer])
    }

    private ObservedCall<?> call(List<ClientRequestObserver> observers) {
        observedCall(observers)
    }

    private ObservedCall<?> observedCall(List<ClientRequestObserver> observers, Consumer<HttpHeaders> headerObserver = null) {
        new ObservedCall<>(codec, codec.responseType(Argument.mapOf(String, Object), false), false, false, Outcome.RESPONSE, headerObserver,
                observers.toArray(new ClientRequestObserver[0]), 'Lookup', OperationType.QUERY)
    }

    private static HttpResponse<byte[]> response(String body) {
        HttpResponse.ok(body.getBytes(StandardCharsets.UTF_8))
    }

    private static final class RecordingObserver implements ClientRequestObserver {

        final List<String> startedNames = new CopyOnWriteArrayList<>()
        final List<OperationType> startedTypes = new CopyOnWriteArrayList<>()
        final List<Object> startedTokens = new CopyOnWriteArrayList<>()
        final List<Object> endedTokens = new CopyOnWriteArrayList<>()
        final List<ClientRequestOutcome> outcomes = new CopyOnWriteArrayList<>()

        @Override
        Object start(String operationName, OperationType operationType) {
            Object token = new Object()
            startedNames.add(operationName)
            startedTypes.add(operationType)
            startedTokens.add(token)
            token
        }

        @Override
        void end(Object token, String operationName, OperationType operationType, ClientRequestOutcome outcome) {
            endedTokens.add(token)
            outcomes.add(outcome)
        }
    }

    private static final class TestSubscription implements Subscription {

        boolean cancelled

        @Override
        void request(long n) {
        }

        @Override
        void cancel() {
            cancelled = true
        }
    }

    private static final class FailingObserver implements ClientRequestObserver {

        private final boolean failStart
        private final boolean failEnd
        int endCalls

        FailingObserver(boolean failStart, boolean failEnd) {
            this.failStart = failStart
            this.failEnd = failEnd
        }

        @Override
        Object start(String operationName, OperationType operationType) {
            if (failStart) {
                throw new IllegalStateException('start failed')
            }
            new Object()
        }

        @Override
        void end(Object token, String operationName, OperationType operationType, ClientRequestOutcome outcome) {
            endCalls++
            if (failEnd) {
                throw new IllegalStateException('end failed')
            }
        }
    }
}
