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
import io.micronaut.graphql.tools.client.GraphQLClientAttributes
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestObserver
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestOutcome
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.exceptions.HttpClientResponseException
import org.reactivestreams.Publisher
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import java.util.function.Supplier

class DefaultGraphQLHttpClientObservationSpec extends Specification {

    @Shared @AutoCleanup ApplicationContext context
    @Shared GraphQLCodec codec

    void setupSpec() {
        context = ApplicationContext.run()
        codec = context.getBean(GraphQLCodec)
    }

    void "an empty observer list reuses the shared roster"() {
        expect:
        DefaultGraphQLHttpClient.snapshotObservers([]).is(DefaultGraphQLHttpClient.EMPTY_OBSERVERS)
    }

    void "observers keep canonical tags after customization and remove anonymous names"() {
        given:
        def observer = new RecordingObserver()
        def secondObserver = new RecordingObserver()
        def transport = Mock(HttpClient)
        def requests = []
        2 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> { HttpRequest<?> request, Argument body, Argument error ->
            requests.add(request)
            new CompletePublisher()
        }
        def client = client(transport, observer, secondObserver)
        def visibleNames = []
        def visibleTypes = []
        def responseHeaders = new AtomicInteger()
        def customizer = { MutableHttpRequest<?> request ->
            visibleNames.add(request.getAttribute(GraphQLClientAttributes.OPERATION_NAME, String).orElse(null))
            visibleTypes.add(request.getAttribute(GraphQLClientAttributes.OPERATION_TYPE, OperationType).orElse(null))
            request.setAttribute(GraphQLClientAttributes.OPERATION_NAME, 'Customized')
            request.setAttribute(GraphQLClientAttributes.OPERATION_TYPE, OperationType.MUTATION)
        } as Consumer<MutableHttpRequest<?>>

        when:
        client.executeObserved(request('Original', OperationType.QUERY), customizer, { HttpHeaders headers -> responseHeaders.incrementAndGet() })
                .get(1, TimeUnit.SECONDS)
        client.executeAsync(request(null, OperationType.QUERY), customizer).get(1, TimeUnit.SECONDS)

        then:
        visibleNames == ['Original', null]
        visibleTypes == [OperationType.QUERY, OperationType.QUERY]
        observer.startedNames == ['Original', null]
        observer.startedTypes == [OperationType.QUERY, OperationType.QUERY]
        observer.outcomes == [ClientRequestOutcome.SUCCESS, ClientRequestOutcome.SUCCESS]
        secondObserver.startedNames == ['Original', null]
        secondObserver.startedTypes == [OperationType.QUERY, OperationType.QUERY]
        secondObserver.outcomes == [ClientRequestOutcome.SUCCESS, ClientRequestOutcome.SUCCESS]
        responseHeaders.get() == 1
        requests[0].getAttribute(GraphQLClientAttributes.OPERATION_NAME, String).orElse(null) == 'Original'
        requests[1].getAttribute(GraphQLClientAttributes.OPERATION_NAME, String).isEmpty()
        requests.collect { it.getAttribute(GraphQLClientAttributes.OPERATION_TYPE, OperationType).orElse(null) } ==
                [OperationType.QUERY, OperationType.QUERY]
    }

    void "a synchronous #stage failure ends the observation once"() {
        given:
        def observer = new RecordingObserver()
        def failure = new IllegalStateException('synchronous transport failure')
        def subscription = new RecordingSubscription()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> {
            if (stage == 'exchange') {
                throw failure
            }
            new FailingPublisher(failure, subscription)
        }
        def client = client(transport, observer)

        when:
        client.executeAsync(request('Lookup', OperationType.QUERY)).get(1, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause.is(failure)
        observer.startedNames == ['Lookup']
        observer.outcomes == [ClientRequestOutcome.ERROR]
        subscription.cancelled == (stage == 'subscribe')

        where:
        stage << ['exchange', 'subscribe']
    }

    void "an externally completed #completion future ends the observation before a late response"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        boolean completed = completion == 'value'
                ? future.complete(null)
                : future.completeExceptionally(new TimeoutException('request timed out'))

        then:
        completed
        observer.outcomes == [ClientRequestOutcome.ERROR]

        when:
        publisher.respond()

        then:
        observer.outcomes == [ClientRequestOutcome.ERROR]

        where:
        completion << ['value', 'timeout']
    }

    void "a synchronous completion callback does not hold the call monitor"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        def callbackEntered = new CountDownLatch(1)
        def cancelStarted = new CountDownLatch(1)
        def cancelResult = new CompletableFuture<Boolean>()
        def callbackFailure = new AtomicReference<Throwable>()
        def cancelThread = new Thread({
            cancelStarted.countDown()
            cancelResult.complete(future.cancel(false))
        }, 'graphql-client-terminal-cancel')
        cancelThread.daemon = true
        future.whenComplete { result, failure ->
            callbackEntered.countDown()
            cancelThread.start()
            try {
                if (!cancelStarted.await(10, TimeUnit.SECONDS)) {
                    throw new TimeoutException('the cancellation thread did not start')
                }
                if (cancelResult.get(10, TimeUnit.SECONDS)) {
                    callbackFailure.set(new AssertionError('cancelling an already-completed call returned true'))
                }
            } catch (Throwable e) {
                callbackFailure.set(e)
            }
        }
        try {
            publisher.respond()
        } finally {
            cancelThread.join(12_000)
        }

        then:
        callbackEntered.getCount() == 0
        callbackFailure.get() == null
        cancelResult.get(1, TimeUnit.SECONDS) == false
        future.get(1, TimeUnit.SECONDS).data() == [a: 1]
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
        !cancelThread.isAlive()
    }

    void "a synchronous future continuation sees the published outcome"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        def callbackOutcomes = new AtomicReference<List<ClientRequestOutcome>>()
        def dependent = future.thenApply { result ->
            callbackOutcomes.set(new ArrayList<>(observer.outcomes))
            result
        }
        publisher.respond()

        then:
        callbackOutcomes.get() == [ClientRequestOutcome.SUCCESS]
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
        dependent.get(1, TimeUnit.SECONDS).data() == [a: 1]
    }

    void "an inline continuation sees an immediate obtrusion"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        def dependent = future.thenApply { result ->
            future.obtrudeValue(null)
            future.join()
        }
        publisher.respond()

        then:
        dependent.get(1, TimeUnit.SECONDS) == null
        future.get(1, TimeUnit.SECONDS) == null
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
    }

    void "a public #timeoutMode completion ends the observation as an error"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        if (timeoutMode == 'orTimeout') {
            future.orTimeout(50, TimeUnit.MILLISECONDS)
        } else {
            future.completeOnTimeout(null, 50, TimeUnit.MILLISECONDS)
        }
        Object result = null
        Throwable failure = null
        try {
            result = future.get(2, TimeUnit.SECONDS)
        } catch (ExecutionException e) {
            failure = e.cause
        }

        then:
        if (timeoutMode == 'orTimeout') {
            failure instanceof TimeoutException
        } else {
            result == null
            failure == null
        }
        observer.outcomes == [ClientRequestOutcome.ERROR]

        when:
        publisher.respond()

        then:
        observer.outcomes == [ClientRequestOutcome.ERROR]

        where:
        timeoutMode << ['orTimeout', 'completeOnTimeout']
    }

    void "completeAsync preserves supplier failures and skips an already completed source"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def firstClient = client(transport, observer)
        def queuedTasks = []
        Executor executor = { Runnable task -> queuedTasks.add(task) } as Executor
        def failure = new IllegalArgumentException('async supplier failed')

        when:
        CompletableFuture<?> future = firstClient.executeAsync(request('Lookup', OperationType.QUERY))
        future.completeAsync({ -> throw failure } as Supplier<Object>, executor)

        then:
        !future.isDone()
        observer.outcomes.isEmpty()
        queuedTasks.size() == 1

        when:
        queuedTasks.remove(0).run()
        CompletionException completion = null
        try {
            future.join()
        } catch (CompletionException e) {
            completion = e
        }

        then:
        completion != null
        completion.cause.is(failure)
        observer.outcomes == [ClientRequestOutcome.ERROR]

        when:
        publisher.respond()

        then:
        observer.outcomes == [ClientRequestOutcome.ERROR]

        when:
        def completedPublisher = new DelayedPublisher()
        def completedTransport = Mock(HttpClient)
        1 * completedTransport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> completedPublisher
        def completedObserver = new RecordingObserver()
        CompletableFuture<?> completedFuture = client(completedTransport, completedObserver)
                .executeAsync(request('AlreadyDone', OperationType.QUERY))
        completedPublisher.respond()
        def supplierCalls = new AtomicInteger()
        def completedTasks = []
        Executor completedExecutor = { Runnable task -> completedTasks.add(task) } as Executor
        completedFuture.completeAsync({ -> supplierCalls.incrementAndGet(); null } as Supplier<Object>, completedExecutor)
        completedTasks.remove(0).run()

        then:
        supplierCalls.get() == 0
        completedFuture.get(1, TimeUnit.SECONDS).data() == [a: 1]
        completedObserver.outcomes == [ClientRequestOutcome.SUCCESS]
    }

    void "obtruding a pending result ends the observation as an error"() {
        given:
        def observer = new RecordingObserver()
        def valuePublisher = new DelayedPublisher()
        def failurePublisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        2 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >>> [valuePublisher, failurePublisher]
        def client = client(transport, observer)
        def failure = new IllegalStateException('obtruded failure')

        when:
        CompletableFuture<?> valueFuture = client.executeAsync(request('Value', OperationType.QUERY))
        CompletableFuture<?> failureFuture = client.executeAsync(request('Failure', OperationType.QUERY))
        valueFuture.obtrudeValue(null)
        failureFuture.obtrudeException(failure)
        valuePublisher.respond()
        failurePublisher.respond()

        then:
        valueFuture.get(1, TimeUnit.SECONDS) == null
        failureFuture.handle { value, thrown -> thrown }.get(1, TimeUnit.SECONDS).is(failure)
        observer.outcomes == [ClientRequestOutcome.ERROR, ClientRequestOutcome.ERROR]
    }

    void "an obtrusion during observer notification is applied after the initial result (#exceptional)"() {
        given:
        def observer = new ReentrantObtrusionObserver(exceptional)
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        observer.future = future
        def firstContinuation = exceptional
                ? future.handle { value, failure -> failure }
                : future.thenApply { value -> value }
        publisher.respond()

        then:
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
        if (exceptional) {
            firstContinuation.get(1, TimeUnit.SECONDS).is(observer.failure)
            future.handle { value, failure -> failure }.get(1, TimeUnit.SECONDS).is(observer.failure)
        } else {
            firstContinuation.get(1, TimeUnit.SECONDS) == null
            future.get(1, TimeUnit.SECONDS) == null
        }

        where:
        exceptional << [false, true]
    }

    void "an observer cannot cancel a successful transport result from its end hook"() {
        given:
        def observer = new ReentrantCancellationObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        observer.future = future
        publisher.respond()

        then:
        !observer.cancellationAccepted
        future.get(1, TimeUnit.SECONDS).data() == [a: 1]
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
    }

    void "repeated cancellation retains CompletableFuture semantics and ends the observation once"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        boolean firstCancellation = future.cancel(false)
        boolean secondCancellation = future.cancel(false)
        publisher.respond()

        then:
        firstCancellation
        secondCancellation
        future.isCancelled()
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "cancelling a call completed with CancellationException cancels its subscription"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        boolean completed = future.completeExceptionally(new CancellationException('cancelled externally'))
        boolean cancelled = future.cancel(true)

        then:
        completed
        cancelled
        future.isCancelled()
        publisher.subscription.cancelled
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "a null external failure leaves response completion available"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        future.completeExceptionally(null)

        then:
        thrown(NullPointerException)

        when:
        publisher.respond()

        then:
        future.get(1, TimeUnit.SECONDS).data() == [a: 1]
        observer.outcomes == [ClientRequestOutcome.SUCCESS]
    }

    void "an inline completeAsync supplier ends the observation as an error"() {
        given:
        def observer = new RecordingObserver()
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> publisher
        def client = client(transport, observer)
        def inlineExecutor = { Runnable task -> task.run() } as Executor

        when:
        CompletableFuture<?> future = client.executeAsync(request('Lookup', OperationType.QUERY))
        future.completeAsync({ -> null } as Supplier<Object>, inlineExecutor)

        then:
        future.get(1, TimeUnit.SECONDS) == null
        observer.outcomes == [ClientRequestOutcome.ERROR]

        when:
        publisher.respond()

        then:
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "a call that fails on an error status ends its observation as an error"() {
        given:
        def observer = new RecordingObserver()
        def transport = Mock(HttpClient)
        1 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> new Publisher<HttpResponse<byte[]>>() {
            @Override
            void subscribe(Subscriber<? super HttpResponse<byte[]>> subscriber) {
                subscriber.onSubscribe(new RecordingSubscription())
                subscriber.onNext(HttpResponse.<byte[]>status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body('{"errors":[{"message":"overloaded"}]}'.getBytes(StandardCharsets.UTF_8)))
                subscriber.onComplete()
            }
        }
        def client = new DefaultGraphQLHttpClient(transport, codec, '/graphql', '/graphql', CookieJar.Limits.DEFAULT,
                [observer] as ClientRequestObserver[], [:], java.time.Clock.systemUTC(), true)

        when:
        client.executeAsync(request('Lookup', OperationType.QUERY)).get(1, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause instanceof io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
        e.cause.status == 503
        observer.startedNames == ['Lookup']
        observer.outcomes == [ClientRequestOutcome.ERROR]
    }

    void "a session stores cookies from a late #responseKind response"() {
        given:
        def publisher = new DelayedPublisher()
        def transport = Mock(HttpClient)
        def requests = []
        2 * transport.exchange(_ as HttpRequest, _ as Argument, _ as Argument) >> { HttpRequest<?> httpRequest, Argument body, Argument error ->
            requests.add(httpRequest)
            requests.size() == 1 ? publisher : new CompletePublisher()
        }
        def session = client(transport).newSession()

        when:
        CompletableFuture<?> future = session.executeAsync(request('Lookup', OperationType.QUERY))
        boolean completed = future.complete(null)
        publisher.respond('sid=abc; Path=/graphql', responseKind == 'HTTP error')
        session.executeAsync(request('Lookup', OperationType.QUERY)).join()

        then:
        completed
        requests.size() == 2
        requests[1].headers.get(HttpHeaders.COOKIE) == 'sid=abc'

        where:
        responseKind << ['success', 'HTTP error']
    }

    private DefaultGraphQLHttpClient client(HttpClient transport, ClientRequestObserver... observers) {
        new DefaultGraphQLHttpClient(transport, codec, '/graphql', '/graphql', observers)
    }

    private static GraphQLRequest<Map<String, Object>> request(String name, OperationType type) {
        GraphQLRequest.builder().document('{ a }').operationName(name).operationType(type).build()
    }

    private static final class RecordingObserver implements ClientRequestObserver {

        final List<String> startedNames = []
        final List<OperationType> startedTypes = []
        final List<ClientRequestOutcome> outcomes = []

        @Override
        Object start(String operationName, OperationType operationType) {
            startedNames.add(operationName)
            startedTypes.add(operationType)
            new Object()
        }

        @Override
        void end(Object token, String operationName, OperationType operationType, ClientRequestOutcome outcome) {
            outcomes.add(outcome)
        }
    }

    private static final class ReentrantCancellationObserver implements ClientRequestObserver {

        CompletableFuture<?> future
        boolean cancellationAccepted
        final List<ClientRequestOutcome> outcomes = []

        @Override
        Object start(String operationName, OperationType operationType) {
            new Object()
        }

        @Override
        void end(Object token, String operationName, OperationType operationType, ClientRequestOutcome outcome) {
            outcomes.add(outcome)
            cancellationAccepted = future.cancel(false)
        }
    }

    private static final class ReentrantObtrusionObserver implements ClientRequestObserver {

        private final boolean exceptional
        final IllegalStateException failure = new IllegalStateException('reentrant obtrusion')
        CompletableFuture<?> future
        final List<ClientRequestOutcome> outcomes = []

        ReentrantObtrusionObserver(boolean exceptional) {
            this.exceptional = exceptional
        }

        @Override
        Object start(String operationName, OperationType operationType) {
            new Object()
        }

        @Override
        void end(Object token, String operationName, OperationType operationType, ClientRequestOutcome outcome) {
            outcomes.add(outcome)
            if (exceptional) {
                future.obtrudeException(failure)
            } else {
                future.obtrudeValue(null)
            }
        }
    }

    private static final class CompletePublisher implements Publisher<HttpResponse<byte[]>> {

        @Override
        void subscribe(Subscriber<? super HttpResponse<byte[]>> subscriber) {
            subscriber.onSubscribe(new RecordingSubscription())
            subscriber.onNext(HttpResponse.ok('{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)))
            subscriber.onComplete()
        }
    }

    private static final class FailingPublisher implements Publisher<HttpResponse<byte[]>> {

        private final Throwable failure
        private final RecordingSubscription subscription

        FailingPublisher(Throwable failure, RecordingSubscription subscription) {
            this.failure = failure
            this.subscription = subscription
        }

        @Override
        void subscribe(Subscriber<? super HttpResponse<byte[]>> subscriber) {
            subscriber.onSubscribe(subscription)
            throw failure
        }
    }

    private static final class DelayedPublisher implements Publisher<HttpResponse<byte[]>> {

        private Subscriber<? super HttpResponse<byte[]>> subscriber
        final RecordingSubscription subscription = new RecordingSubscription()

        @Override
        void subscribe(Subscriber<? super HttpResponse<byte[]>> subscriber) {
            this.subscriber = subscriber
            subscriber.onSubscribe(subscription)
        }

        void respond() {
            subscriber.onNext(HttpResponse.ok('{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)))
            subscriber.onComplete()
        }

        void respond(String setCookie, boolean error = false) {
            byte[] body = '{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)
            HttpResponse<byte[]> response = error
                    ? HttpResponse.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body)
                    : HttpResponse.ok(body)
            response.header(HttpHeaders.SET_COOKIE, setCookie)
            if (error) {
                subscriber.onError(new HttpClientResponseException('late response failure', response))
            } else {
                subscriber.onNext(response)
            }
            subscriber.onComplete()
        }
    }

    private static final class RecordingSubscription implements Subscription {

        boolean cancelled

        @Override
        void request(long n) {
        }

        @Override
        void cancel() {
            cancelled = true
        }
    }
}
