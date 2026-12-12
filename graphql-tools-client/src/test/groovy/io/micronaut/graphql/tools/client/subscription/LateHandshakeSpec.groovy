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
import java.util.function.Consumer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * A handshake that completes after the subscription was ended. The real Micronaut WebSocket client connects through a relay that holds
 * the server's answer, so the handshake completes only when the test releases it; Micronaut then opens the socket with no subscription
 * left to receive it, and the socket must still be closed.
 */
class LateHandshakeSpec extends Specification {

    /** The ack timeout of the client that times out during the handshake. The handshake is held longer than this. */
    private static final Duration IMPATIENT = Duration.ofMillis(400)

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()

    private HoldingProxy proxy

    void cleanup() {
        proxy?.close()
    }

    private DefaultGraphQLWebSocketClient clientVia(int port, Duration ackTimeout) {
        new DefaultGraphQLWebSocketClient(
                context.getBean(WebSocketClientRegistry).resolveWebSocketClient(null, LoadBalancer.fixed(URI.create("ws://localhost:$port")), null, context),
                context.getBean(GraphQLCodec), context.getBean(TaskScheduler, Qualifiers.byName(TaskExecutors.SCHEDULED)),
                ackTimeout, context.getBean(GraphQLClientConfiguration.Subscriptions).maxPendingResults,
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
        def client = clientVia(proxy.port(), IMPATIENT)
        def label = label()

        when: "the timeout ends the subscription before the handshake completes"
        Flux.from(client.subscribe(ticks(), null, labelled(label))).collectList().block(Duration.ofSeconds(10))

        then:
        thrown(GraphQLConnectionTimeoutException)

        when: "the handshake completes after the timeout"
        proxy.release()

        then: "the server sees the socket, and the client closes it with the timeout code 4408"
        new PollingConditions(timeout: 5).eventually {
            assert StubSocket.connections(label).size() == 1
        }
        StubSocket.connection(label).closed.get(5, TimeUnit.SECONDS) == 4408
        StubSocket.connection(label).received.isEmpty()
    }
}
