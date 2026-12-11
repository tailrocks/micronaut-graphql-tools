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
package example.client

import groovy.transform.Canonical
import io.micronaut.context.BeanContext
import io.micronaut.context.annotation.Property
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient
import io.micronaut.http.client.LoadBalancer
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import io.micronaut.websocket.WebSocketClient
import io.micronaut.websocket.WebSocketClientRegistry
import jakarta.inject.Inject
import jakarta.inject.Named
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import reactor.core.publisher.Flux
import spock.lang.IgnoreIf
import spock.lang.Specification

import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

// the JDK HTTP client has no WebSocket support
@IgnoreIf({ System.getProperty('graphql.test.http-client') == 'jdk' })
@MicronautTest
@Property(name = 'micronaut.graphql.tools.client.subscriptions.max-pending-results', value = '2')
class SubscriptionClientTest extends Specification {

    // tag::models[]
    @Serdeable
    @Canonical
    static class Tick {
        int ticks
    }

    @Serdeable
    @Canonical
    static class Credentials {
        String token
    }
    // end::models[]

    // tag::client[]
    @Inject
    @GraphQLClient(id = '/', webSocketEndpoint = '/subscriptions')
    GraphQLWebSocketClient client
    // end::client[]

    @Inject
    @GraphQLClient(id = '/', webSocketEndpoint = '/legacy-subscriptions')
    GraphQLWebSocketClient legacy

    @Inject
    GraphQLClientConfiguration.Subscriptions subscriptions

    @Inject
    GraphQLCodec codec

    @Inject
    WebSocketClientRegistry<?> webSocketClients

    @Inject
    BeanContext beanContext

    @Inject
    @Named(TaskExecutors.SCHEDULED)
    TaskScheduler scheduler

    private static final Duration WAIT = Duration.ofSeconds(10)

    private static GraphQLRequest<Tick> ticks(boolean hang, String label = UUID.randomUUID().toString(), int count = 3) {
        GraphQLRequest.builder(Tick)
                .document('subscription Ticks($hang: Boolean, $label: String, $count: Int) { ticks }')
                .operationName('Ticks')
                .variable('hang', hang)
                .variable('label', label)
                .variable('count', count)
                .build()
    }

    def 'an authenticated subscription streams the results'() {
        when:
        // tag::authenticated[]
        String label = UUID.randomUUID().toString()
        List<GraphQLResponse<Tick>> results = Flux.from(client.subscribe(ticks(false, label), new Credentials('secret')))
                .collectList().block(WAIT)

        then:
        results*.data() == [new Tick(1), new Tick(2), new Tick(3)]
        // end::authenticated[]
        SubscriptionServer.connection(label).received[0] == '{"type":"connection_init","payload":{"token":"secret"}}'
    }

    def 'a map is a connection payload too'() {
        expect:
        Flux.from(client.subscribe(ticks(false), [token: 'secret'])).collectList().block(WAIT).size() == 3
    }

    def 'a rejection is its own exception'() {
        when:
        // tag::rejected[]
        Flux.from(client.subscribe(ticks(false), new Credentials('wrong'))).blockLast(WAIT)

        then:
        GraphQLConnectionRejectedException rejected = thrown()
        rejected.closeCode == 4403
        // end::rejected[]
        rejected.code == 'connection-rejected'
    }

    def 'a missing acknowledgement is its own exception'() {
        when:
        // tag::ack-timeout[]
        Flux.from(client.subscribe(ticks(false), new Credentials('silent'))).blockLast(WAIT)

        then:
        GraphQLConnectionTimeoutException timeout = thrown()
        timeout.timeout == Duration.ofSeconds(3)
        // end::ack-timeout[]
        timeout.code == 'connection-ack-timeout'
    }

    def 'a server that never answers the upgrade times out the handshake'() {
        given:
        def silent = new ServerSocket(0)
        def accepted = new AtomicReference<Socket>()
        Thread acceptor = new Thread({
            try {
                accepted.set(silent.accept())
            } catch (IOException ignored) {
                // the socket is closed by the test
            }
        } as Runnable, 'silent-upgrade-server')
        acceptor.daemon = true
        acceptor.start()
        WebSocketClient transport = webSocketClients.resolveWebSocketClient(null,
                LoadBalancer.fixed(URI.create("ws://localhost:${silent.localPort}")), null, beanContext)
        def handshaking = new DefaultGraphQLWebSocketClient(transport, codec, scheduler, subscriptions.connectionAckTimeout, 2, '/graphql-ws')

        when:
        Flux.from(handshaking.subscribe(ticks(false))).blockLast(WAIT)

        then:
        GraphQLConnectionTimeoutException timeout = thrown()
        timeout.timeout == subscriptions.connectionAckTimeout
        timeout.code == 'connection-ack-timeout'
        acceptor.join(WAIT.toMillis())
        accepted.get() != null

        cleanup:
        transport?.close()
        accepted.get()?.close()
        silent?.close()
    }

    def 'a transport close code is reported with the code'() {
        when:
        // tag::close-code[]
        Flux.from(client.subscribe(ticks(false), new Credentials('expired'))).blockLast(WAIT)

        then:
        GraphQLSubscriptionException closed = thrown()
        closed.closeCode == 4401
        // end::close-code[]
        closed.code == 'subscription-closed'
    }

    def 'cancelling sends complete and closes with normal closure'() {
        when:
        // tag::cancel[]
        String label = UUID.randomUUID().toString()
        List<GraphQLResponse<Tick>> first = Flux.from(client.subscribe(ticks(true, label, 1), new Credentials('secret')))
                .take(1).collectList().block(WAIT)

        then:
        first*.data() == [new Tick(1)]
        // end::cancel[]
        def connection = SubscriptionServer.connection(label)
        connection.closed.get(10, TimeUnit.SECONDS) == 1000
        connection.received.last() == '{"id":"1","type":"complete"}'
    }

    def 'an authenticated subscription fails when its configured pending result limit is exceeded'() {
        given:
        String label = UUID.randomUUID().toString()
        def terminal = new CountDownLatch(1)
        def results = new AtomicInteger()
        def completed = new AtomicBoolean()
        def failure = new AtomicReference<Throwable>()
        def demand = new AtomicReference<Subscription>()

        when:
        client.subscribe(ticks(true, label), new Credentials('secret')).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription subscription) {
                // Keep demand at zero so the server's three results exceed the configured limit of two.
                demand.set(subscription)
            }

            void onNext(GraphQLResponse<Tick> result) {
                results.incrementAndGet()
            }

            void onError(Throwable throwable) {
                failure.set(throwable)
                terminal.countDown()
            }

            void onComplete() {
                completed.set(true)
                terminal.countDown()
            }
        })
        boolean terminalSignal = terminal.await(WAIT.toSeconds(), TimeUnit.SECONDS)
        if (!terminalSignal) {
            demand.get().cancel()
        }

        then:
        terminalSignal
        failure.get() instanceof GraphQLSubscriptionOverflowException
        GraphQLSubscriptionOverflowException overflow = (GraphQLSubscriptionOverflowException) failure.get()
        overflow.code == 'subscription-overflow'
        overflow.closeCode == 1008
        results.get() == 0
        !completed.get()
        SubscriptionServer.connection(label).closed.get(WAIT.toSeconds(), TimeUnit.SECONDS) == 1008
    }

    def 'a server that speaks another subprotocol is named'() {
        when:
        // tag::subprotocol[]
        Flux.from(legacy.subscribe(ticks(false))).blockLast(WAIT)

        then:
        GraphQLSubprotocolException mismatch = thrown()
        mismatch.offered == 'graphql-transport-ws'
        mismatch.negotiated == ''
        // end::subprotocol[]
        mismatch.message.contains('graphql-transport-ws')
    }
}
