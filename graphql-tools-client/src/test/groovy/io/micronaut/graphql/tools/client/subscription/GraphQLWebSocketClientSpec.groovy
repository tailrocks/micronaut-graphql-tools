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
import io.micronaut.core.io.socket.SocketUtils
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.runtime.server.EmbeddedServer
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class GraphQLWebSocketClientSpec extends Specification {

    @Shared int port = SocketUtils.findAvailableTcpPort()
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run(EmbeddedServer, [
            'micronaut.server.port'                                               : port,
            'micronaut.http.services.stub.url'                                    : "http://localhost:$port",
            'micronaut.http.services.prefixed.url'                                : "http://localhost:$port/api",
            'micronaut.graphql.tools.client.subscriptions.connection-ack-timeout' : '400ms',
    ]).applicationContext

    @Shared Clients clients = context.getBean(Clients)

    private static GraphQLRequest<Tick> ticks(Map variables = [:]) {
        GraphQLRequest.builder(Tick).document('subscription Ticks($count: Int, $end: String) { ticks }').operationName('Ticks').variables(variables).build()
    }

    private static List<GraphQLResponse<Tick>> collect(org.reactivestreams.Publisher<GraphQLResponse<Tick>> publisher) {
        Flux.from(publisher).collectList().block(Duration.ofSeconds(10))
    }

    /** A connection payload that names the connection, so that the stub server records it apart from the others. */
    private static Map payload(String label, Map more = [:]) {
        [label: label] + more
    }

    private static String label() {
        UUID.randomUUID().toString()
    }

    private static int closeCodeOf(String label) {
        StubSocket.connection(label).closed.get(5, TimeUnit.SECONDS)
    }

    void "each next message is a response and complete ends the stream"() {
        given:
        def label = label()

        when:
        def results = collect(clients.stub.subscribe(ticks(), payload(label)))
        def connection = StubSocket.connection(label)

        then:
        results*.data() == [new Tick(1), new Tick(2), new Tick(3)]
        results.every { it.errors().isEmpty() && it.hasData() }
        connection.received[0] == '{"type":"connection_init","payload":{"label":"' + label + '"}}'
        connection.received[1].startsWith('{"id":"1","type":"subscribe","payload":{"query":"subscription Ticks')
        connection.received[1].contains('"operationName":"Ticks"')
    }

    void "the payload bean is sent in connection_init"() {
        given:
        def label = label()

        when:
        def results = collect(clients.stub.subscribe(ticks(), new TickPayload('ok', 'secret', label)))

        then:
        results.size() == 3
        StubSocket.connection(label).init == [mode: 'ok', token: 'secret', label: label]
    }

    void "a map is a connection payload too"() {
        given:
        def label = label()

        when:
        collect(clients.stub.subscribe(ticks(), payload(label, [mode: 'ok', n: 2])))

        then:
        StubSocket.connection(label).init == [label: label, mode: 'ok', n: 2]
    }

    void "a rejection with the close code 4403 is a GraphQLConnectionRejectedException"() {
        when:
        collect(clients.stub.subscribe(ticks(), payload(label(), [mode: 'reject'])))

        then:
        def e = thrown(GraphQLConnectionRejectedException)
        e.closeCode == 4403
        e.closeReason == 'Forbidden'
        e.code == 'connection-rejected'
        !(e instanceof GraphQLTransportException)
    }

    void "a missing connection_ack is a GraphQLConnectionTimeoutException and the client closes the connection with 4408"() {
        given:
        def label = label()

        when:
        collect(clients.stub.subscribe(ticks(), payload(label, [mode: 'silent'])))

        then:
        def e = thrown(GraphQLConnectionTimeoutException)
        e.code == 'connection-ack-timeout'
        e.timeout == Duration.ofMillis(400)
        closeCodeOf(label) == 4408
    }

    @Unroll
    void "the close code #code is a GraphQLSubscriptionException with the code"() {
        when:
        collect(clients.stub.subscribe(ticks(), payload(label(), [mode: "close:${code}".toString()])))

        then:
        def e = thrown(GraphQLSubscriptionException)
        e.closeCode == code
        e.closeReason == 'closed'
        e.code == 'subscription-closed'
        e.class == GraphQLSubscriptionException

        where:
        code << [4400, 4401, 4408, 4409, 4429, 1011]
    }

    void "an error message fails the stream with the errors and closes the connection with 1000"() {
        given:
        def label = label()
        def seen = []

        when:
        Flux.from(clients.stub.subscribe(ticks(end: 'error', count: 1), payload(label))).doOnNext { seen << it }.blockLast(Duration.ofSeconds(10))

        then:
        def e = thrown(GraphQLErrorsException)
        e.errors*.message() == ['boom']
        seen*.data() == [new Tick(1)]
        closeCodeOf(label) == 1000
    }

    void "the server closing the connection normally after the results completes the stream"() {
        expect:
        collect(clients.stub.subscribe(ticks(end: 'close', count: 2), payload(label())))*.data() == [new Tick(1), new Tick(2)]
    }

    void "cancelling sends complete and closes the connection with 1000"() {
        given:
        def label = label()

        when:
        def results = Flux.from(clients.stub.subscribe(ticks(end: 'hang', count: 2), payload(label))).take(1).collectList().block(Duration.ofSeconds(10))
        def connection = StubSocket.connection(label)

        then:
        results*.data() == [new Tick(1)]
        connection.closed.get(5, TimeUnit.SECONDS) == 1000
        connection.received.last() == '{"id":"1","type":"complete"}'
    }

    void "a ping is answered with a pong"() {
        given:
        def label = label()

        when:
        collect(clients.stub.subscribe(ticks(), payload(label, [mode: 'ping'])))
        def connection = StubSocket.connection(label)
        connection.closed.get(5, TimeUnit.SECONDS)

        then:
        connection.received.contains('{"type":"pong"}')
    }

    void "a message type that is not in the protocol fails the stream and closes with 4400"() {
        given:
        def label = label()

        when:
        collect(clients.stub.subscribe(ticks(), payload(label, [mode: 'unknown'])))

        then:
        def e = thrown(GraphQLSubscriptionException)
        e.closeCode == 4400
        closeCodeOf(label) == 4400
    }

    void "a server that answers another subprotocol, or none, fails with the offered and the negotiated subprotocol"() {
        when:
        collect(client.subscribe(ticks()))

        then:
        def e = thrown(GraphQLSubprotocolException)
        e.offered == 'graphql-transport-ws'
        e.negotiated == ''
        e.message == '[subprotocol-mismatch] The client offered the subprotocol graphql-transport-ws and the server negotiated none'

        where:
        client << [clients.legacy, clients.plain]
    }

    void "an endpoint that does not upgrade is a transport failure with its status"() {
        when:
        collect(clients.missing.subscribe(ticks()))

        then:
        def e = thrown(GraphQLTransportException)
        e.status == 404
    }

    void "the results are emitted as the subscriber requests them"() {
        given:
        def received = new java.util.concurrent.CopyOnWriteArrayList<Integer>()
        def subscription = new CompletableFuture<Subscription>()
        def finished = new CompletableFuture<Boolean>()
        def next = new java.util.concurrent.LinkedBlockingQueue<Integer>()

        when:
        clients.stub.subscribe(ticks(count: 5), payload(label())).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { subscription.complete(s) }
            void onNext(GraphQLResponse<Tick> t) { received << t.data().ticks; next.add(t.data().ticks) }
            void onError(Throwable t) { finished.completeExceptionally(t) }
            void onComplete() { finished.complete(true) }
        })
        def s = subscription.get(5, TimeUnit.SECONDS)

        then:
        next.poll(300, TimeUnit.MILLISECONDS) == null
        received.isEmpty()

        when:
        s.request(2)

        then:
        next.poll(5, TimeUnit.SECONDS) == 1
        next.poll(5, TimeUnit.SECONDS) == 2
        next.poll(300, TimeUnit.MILLISECONDS) == null
        received == [1, 2]

        when:
        s.request(10)

        then:
        finished.get(5, TimeUnit.SECONDS)
        received == [1, 2, 3, 4, 5]
    }

    void "the subscription is cold: each subscribe opens a connection"() {
        given:
        def label = label()
        def publisher = clients.stub.subscribe(ticks(count: 1), payload(label))

        when:
        collect(publisher)
        collect(publisher)

        then:
        StubSocket.connections(label).size() == 2
    }

    void "the endpoint is resolved against the path of the service"() {
        expect:
        collect(clients.prefixed.subscribe(ticks(count: 1), payload(label())))*.data() == [new Tick(1)]
    }

    void "the WebSocket endpoint is the exact path of the handshake, whatever the HTTP endpoint is"() {
        given:
        def label = label()

        when:
        collect(clients.both.subscribe(ticks(count: 1), payload(label)))

        then:
        StubSocket.connection(label).path == '/subscriptions'
    }

    void "without a WebSocket endpoint the endpoint is the path of the handshake"() {
        given:
        def label = label()

        when:
        collect(clients.endpointOnly.subscribe(ticks(count: 1), payload(label)))

        then:
        StubSocket.connection(label).path == '/subscriptions'
    }

    void "a connection payload that cannot be encoded is reported through the publisher"() {
        when:
        collect(clients.stub.subscribe(ticks(), new Object()))

        then:
        def e = thrown(io.micronaut.graphql.tools.client.exceptions.GraphQLClientException)
        e.code == io.micronaut.graphql.tools.client.exceptions.GraphQLClientException.DECODE_ERROR
    }

    void "a subscriber whose onNext throws is cancelled: the connection is closed with 1000 and nothing more is signalled"() {
        given:
        def label = label()
        def signals = new java.util.concurrent.CopyOnWriteArrayList<String>()

        when:
        clients.stub.subscribe(ticks(end: 'hang', count: 3), payload(label)).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { s.request(Long.MAX_VALUE) }
            void onNext(GraphQLResponse<Tick> t) { signals << 'next'; throw new IllegalStateException('subscriber failed') }
            void onError(Throwable t) { signals << 'error' }
            void onComplete() { signals << 'complete' }
        })
        def deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (StubSocket.connections(label).isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        def connection = StubSocket.connection(label)

        then:
        connection.closed.get(5, TimeUnit.SECONDS) == 1000
        connection.received.last() == '{"id":"1","type":"complete"}'
        signals == ['next']
    }

    void "the timeout of a GraphQLConnectionTimeoutException survives Java serialization"() {
        given:
        def bytes = new ByteArrayOutputStream()
        new ObjectOutputStream(bytes).withCloseable { it.writeObject(new GraphQLConnectionTimeoutException(Duration.ofMillis(400))) }

        when:
        def copy = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())).withCloseable { it.readObject() }

        then:
        copy instanceof GraphQLConnectionTimeoutException
        copy.timeout == Duration.ofMillis(400)
        copy.code == 'connection-ack-timeout'
    }
}
