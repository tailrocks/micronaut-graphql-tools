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
package io.micronaut.graphql.tools.client.subscription

import io.micronaut.context.ApplicationContext
import io.micronaut.core.version.VersionUtils
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.client.LoadBalancer
import io.micronaut.inject.qualifiers.Qualifiers
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.websocket.WebSocketClientRegistry
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.function.Consumer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * A handshake that completes after the subscription was ended. The real Micronaut WebSocket client connects through a relay that holds
 * the server's answer, so the handshake completes only when the test releases it; Micronaut then opens the socket with no subscription
 * left to receive it, and the socket must still be closed.
 */
class LateHandshakeSpec extends Specification {

    /** The ack timeout of the client that times out during the handshake. It never elapses: the test fires the timeout itself. */
    private static final Duration IMPATIENT = Duration.ofSeconds(30)

    /** From core 5.3 a cancelled connect closes the socket. Core 5.2 ignores the cancel once the TCP connection stands; UnansweredHandshakeSpec has the bound. */
    private static final boolean CANCEL_CLOSES_THE_CONNECT = VersionUtils.isAtLeastMicronautVersion('5.3.0')

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()

    private HoldingProxy proxy

    void cleanup() {
        proxy?.close()
    }

    /**
     * A scheduler that runs a task only when the test says so. A timeout of the real scheduler would race the connect of the client:
     * a timeout that fires before the handshake request left the client cancels the connect, and then no socket ever reaches the server.
     */
    private static final class ManualScheduler {
        private final List<Runnable> tasks = new CopyOnWriteArrayList<>()
        final TaskScheduler scheduler = [schedule: { Duration delay, Runnable task ->
            tasks << task
            [cancel: { boolean interrupt -> tasks.remove(task) }] as ScheduledFuture
        }] as TaskScheduler

        /** Runs the one task that is scheduled: the ack timeout of the connection, or the grace timer of an abandoned handshake. */
        void fire() {
            assert tasks.size() == 1
            tasks[0].run()
        }

        /** The number of tasks that are scheduled and not cancelled. */
        int pending() {
            tasks.size()
        }
    }

    private DefaultGraphQLWebSocketClient clientVia(int port, Duration ackTimeout, TaskScheduler scheduler = null, ApplicationContext application = null) {
        ApplicationContext context = application ?: this.context
        new DefaultGraphQLWebSocketClient(
                context.getBean(WebSocketClientRegistry).resolveWebSocketClient(null, LoadBalancer.fixed(URI.create("ws://localhost:$port")), null, context),
                context.getBean(GraphQLCodec), scheduler ?: context.getBean(TaskScheduler, Qualifiers.byName(TaskExecutors.SCHEDULED)),
                ackTimeout, null, context.getBean(GraphQLClientConfiguration.Subscriptions).maxPendingResults,
                '/subscriptions')
    }

    private static GraphQLRequest<Tick> ticks() {
        GraphQLRequest.builder(Tick).document('subscription Ticks($count: Int, $end: String) { ticks }').operationName('Ticks').variables([:]).build()
    }

    private static String label() {
        UUID.randomUUID().toString()
    }

    private static Consumer<MutableHttpRequest<?>> labelled(String label) {
        { r -> r.header(StubSocket.HANDSHAKE_LABEL, label) } as Consumer
    }

    void "a handshake that completes after the subscriber cancelled closes the socket with 1000"() {
        given: "a handshake that the relay holds until the test releases it"
        proxy = new HoldingProxy(server.port)
        def client = clientVia(proxy.port(), Duration.ofSeconds(30))
        def label = label()
        def subscription = new CompletableFuture<Subscription>()
        def signals = new CopyOnWriteArrayList<String>()
        client.subscribe(ticks(), null, labelled(label)).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { subscription.complete(s) }
            void onNext(GraphQLResponse<Tick> t) { signals << 'next' }
            void onError(Throwable t) { signals << 'error' }
            void onComplete() { signals << 'complete' }
        })

        when: "the subscriber cancels while the handshake is in flight, and the handshake completes afterwards"
        proxy.started().get(5, TimeUnit.SECONDS)
        subscription.get(5, TimeUnit.SECONDS).cancel()
        proxy.release()

        then: "the server sees the socket, and the client closes it with 1000 without a message or a signal"
        new PollingConditions(timeout: 5).eventually {
            assert StubSocket.connections(label).size() == 1
        }
        StubSocket.connection(label).closed.get(5, TimeUnit.SECONDS) == 1000
        StubSocket.connection(label).received.isEmpty()
        signals.isEmpty()
    }

    void "a handshake that completes after the handshake timed out closes the socket with 4408"() {
        given: "a handshake that the relay holds longer than the timeout"
        proxy = new HoldingProxy(server.port)
        def manual = new ManualScheduler()
        def client = clientVia(proxy.port(), IMPATIENT, manual.scheduler)
        def label = label()
        def result = Flux.from(client.subscribe(ticks(), null, labelled(label))).collectList().toFuture()

        when: "the timeout ends the subscription after the handshake request left the client and before the handshake completes"
        proxy.started().get(5, TimeUnit.SECONDS)
        manual.fire()
        result.get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause instanceof GraphQLConnectionTimeoutException

        when: "the handshake completes after the timeout"
        proxy.release()

        then: "the server sees the socket, and the client closes it with the timeout code 4408"
        new PollingConditions(timeout: 5).eventually {
            assert StubSocket.connections(label).size() == 1
        }
        StubSocket.connection(label).closed.get(5, TimeUnit.SECONDS) == 4408
        StubSocket.connection(label).received.isEmpty()

        and: "no timer is left behind: the completion ended the grace period"
        new PollingConditions(timeout: 5).eventually {
            assert manual.pending() == 0
        }
    }

    void "a handshake that is still pending after the grace period of a timeout is aborted"() {
        given: "a handshake that the relay holds for good"
        proxy = new HoldingProxy(server.port)
        def manual = new ManualScheduler()
        def client = clientVia(proxy.port(), IMPATIENT, manual.scheduler)
        def label = label()
        def result = Flux.from(client.subscribe(ticks(), null, labelled(label))).collectList().toFuture()

        when: "the timeout ends the subscription, and the grace period ends with the handshake still pending"
        proxy.started().get(5, TimeUnit.SECONDS)
        manual.fire()
        result.get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause instanceof GraphQLConnectionTimeoutException
        manual.pending() == 1
        !proxy.clientClosed().isDone()

        when:
        manual.fire()

        then: "the client closes its connection to the relay: nothing stays open while the server waits (core 5.2 keeps it)"
        CANCEL_CLOSES_THE_CONNECT ? proxy.clientClosed().get(5, TimeUnit.SECONDS) == null : staysOpen(proxy)
    }

    void "a handshake that is still pending after the grace period of a cancel is aborted"() {
        given: "a handshake that the relay holds for good"
        proxy = new HoldingProxy(server.port)
        def manual = new ManualScheduler()
        def client = clientVia(proxy.port(), IMPATIENT, manual.scheduler)
        def label = label()
        def subscription = new CompletableFuture<Subscription>()
        def signals = new CopyOnWriteArrayList<String>()
        client.subscribe(ticks(), null, labelled(label)).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { subscription.complete(s) }
            void onNext(GraphQLResponse<Tick> t) { signals << 'next' }
            void onError(Throwable t) { signals << 'error' }
            void onComplete() { signals << 'complete' }
        })

        when: "the subscriber cancels, and the grace period ends with the handshake still pending"
        proxy.started().get(5, TimeUnit.SECONDS)
        subscription.get(5, TimeUnit.SECONDS).cancel()
        manual.fire()

        then: "the client closes its connection (core 5.2 keeps it), and nothing is signalled"
        CANCEL_CLOSES_THE_CONNECT ? proxy.clientClosed().get(5, TimeUnit.SECONDS) == null : staysOpen(proxy)
        signals.isEmpty()
    }

    void "no timeout of the HTTP client ends a pending handshake on core 5.2, and closing the application does"() {
        given: "an application whose HTTP client has short timeouts, and a handshake that the relay holds for good"
        def application = ApplicationContext.run(['micronaut.http.client.connect-timeout'  : '1s',
                                                  'micronaut.http.client.read-timeout'     : '1s',
                                                  'micronaut.http.client.read-idle-timeout': '1s'])
        proxy = new HoldingProxy(server.port)
        def manual = new ManualScheduler()
        def client = clientVia(proxy.port(), IMPATIENT, manual.scheduler, application)
        def result = Flux.from(client.subscribe(ticks(), null, labelled(label()))).collectList().toFuture()

        when: "the timeout ends the subscription, and the grace period ends"
        proxy.started().get(5, TimeUnit.SECONDS)
        manual.fire()
        result.get(10, TimeUnit.SECONDS)

        then:
        thrown(ExecutionException)

        when:
        manual.fire()

        then: "three times the longest of those timeouts later the connection is open on core 5.2"
        CANCEL_CLOSES_THE_CONNECT ? proxy.clientClosed().get(5, TimeUnit.SECONDS) == null : staysOpen(proxy)

        when:
        application.close()

        then:
        proxy.clientClosed().get(30, TimeUnit.SECONDS) == null

        cleanup:
        application?.close()
    }

    private static boolean staysOpen(HoldingProxy proxy) {
        Thread.sleep(3000)
        !proxy.clientClosed().isDone()
    }

    void "a handshake that completes while the timeout error is delivered closes the socket with 4408"() {
        given: "a subscriber that lets the handshake complete from inside onError, and returns only after the client opened the socket"
        proxy = new HoldingProxy(server.port)
        def manual = new ManualScheduler()
        def client = clientVia(proxy.port(), IMPATIENT, manual.scheduler)
        def label = label()
        def errors = new CopyOnWriteArrayList<Throwable>()
        def ended = new CompletableFuture<Void>()
        client.subscribe(ticks(), null, labelled(label)).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { s.request(1) }
            void onNext(GraphQLResponse<Tick> t) { }
            void onError(Throwable t) {
                errors << t
                try {
                    proxy.release()
                    // the client has opened the socket and closed it again before this signal returns: the server sees the socket at the
                    // handshake, before the client decided on a close code, so waiting for the connection alone would let the signal return too early
                    new PollingConditions(timeout: 5).eventually {
                        assert StubSocket.connections(label).size() == 1
                        assert StubSocket.connection(label).closed.done
                    }
                } finally {
                    ended.complete(null)
                }
            }
            void onComplete() { ended.complete(null) }
        })

        when: "the timeout ends the subscription, and the handshake completes before the timeout handling returned"
        proxy.started().get(5, TimeUnit.SECONDS)
        manual.fire()
        ended.get(10, TimeUnit.SECONDS)

        then: "the client closes the socket with the timeout code 4408, not with the cancel code 1000"
        errors.size() == 1
        errors[0] instanceof GraphQLConnectionTimeoutException
        new PollingConditions(timeout: 5).eventually {
            assert StubSocket.connections(label).size() == 1
        }
        StubSocket.connection(label).closed.get(5, TimeUnit.SECONDS) == 4408
        StubSocket.connection(label).received.isEmpty()
    }
}
