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
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient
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
import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.net.ServerSocket
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class GraphQLWebSocketClientSpec extends Specification {

    /**
     * The acknowledgement timeout of the clients that exist to assert it. The timeout also bounds the WebSocket handshake, so no other
     * test may depend on it: the shared clients wait 30 seconds, and a slow machine does not fail a test that is not about timeouts.
     */
    private static final Duration IMPATIENT = Duration.ofMillis(400)

    // the server binds a free port itself, and the clients learn it: a port that is probed and released can be taken by another JVM
    // before the server binds it
    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared int port = server.port
    /** Accepts no HTTP request: the TCP connection opens, and the WebSocket handshake never completes. */
    @Shared @AutoCleanup ServerSocket silent = new ServerSocket(0)
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run([
            'micronaut.http.services.stub.url'                                    : "http://localhost:$port",
            'micronaut.http.services.prefixed.url'                                : "http://localhost:$port",
            'micronaut.http.services.prefixed.path'                               : '/api',
            'micronaut.http.services.based.url'                                   : "http://localhost:$port",
            'micronaut.http.services.based.path'                                  : '/ws-base/',
            'micronaut.graphql.tools.client.subscriptions.connection-ack-timeout' : '30s',
    ])

    @Shared Clients clients = context.getBean(Clients)

    void setupSpec() {
        // the first connection loads the client and the server classes: the tests with an impatient client start from a warm path
        collect(clients.stub.subscribe(ticks(count: 1), payload(label())))
    }

    private DefaultGraphQLWebSocketClient impatientClient(int serverPort) {
        new DefaultGraphQLWebSocketClient(
                context.getBean(WebSocketClientRegistry).resolveWebSocketClient(null, LoadBalancer.fixed(URI.create("ws://localhost:$serverPort")), null, context),
                context.getBean(GraphQLCodec), context.getBean(TaskScheduler, Qualifiers.byName(TaskExecutors.SCHEDULED)),
                IMPATIENT, null, context.getBean(GraphQLClientConfiguration.Subscriptions).maxPendingResults, '/subscriptions')
    }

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
        collect(impatientClient(port).subscribe(ticks(), payload(label, [mode: 'silent'])))

        then:
        def e = thrown(GraphQLConnectionTimeoutException)
        e.code == 'connection-ack-timeout'
        e.timeout == IMPATIENT
        closeCodeOf(label) == 4408
    }

    void "a handshake that does not complete within the timeout is a GraphQLConnectionTimeoutException"() {
        when:
        collect(impatientClient(silent.localPort).subscribe(ticks(), payload(label())))

        then:
        def e = thrown(GraphQLConnectionTimeoutException)
        e.code == 'connection-ack-timeout'
        e.timeout == IMPATIENT
    }

    void "an acknowledgement in time cancels the timeout: nothing fails once the timeout has passed"() {
        given:
        def label = label()
        def subscription = new CompletableFuture<Subscription>()
        def results = new java.util.concurrent.LinkedBlockingQueue<GraphQLResponse<Tick>>()
        def failures = new java.util.concurrent.LinkedBlockingQueue<Throwable>()

        when:
        impatientClient(port).subscribe(ticks(end: 'hang', count: 1), payload(label)).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { subscription.complete(s); s.request(1) }
            void onNext(GraphQLResponse<Tick> t) { results << t }
            void onError(Throwable t) { failures << t }
            void onComplete() { failures << new IllegalStateException('the stream completed') }
        })
        def first = results.poll(5, TimeUnit.SECONDS)

        then:
        first.data() == new Tick(1)

        when: "one second passes, more than the timeout of 400ms, with the stream still open"
        def failure = failures.poll(1, TimeUnit.SECONDS)
        subscription.get(5, TimeUnit.SECONDS).cancel()

        then:
        failure == null
        closeCodeOf(label) == 1000
    }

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

    /** A context whose HTTP client closes a connection on which nothing is sent or received for two seconds. */
    private ApplicationContext quietLimit(String key) {
        ApplicationContext.run([
                'micronaut.http.services.stub.url'                                   : "http://localhost:$port".toString(),
                'micronaut.http.services.based.url'                                  : "http://localhost:$port".toString(),
                'micronaut.http.services.based.path'                                 : '/ws-base/',
                (key)                                                                : '2s',
                'micronaut.graphql.tools.client.subscriptions.connection-ack-timeout': '30s',
        ])
    }

    /**
     * The core of the build reports its own close of an idle connection with the code 1000, like a close of the server, and the client
     * turns that into a timeout. The floor of the core line reports 1006, which fails the stream by itself.
     */
    private static void assertIdleFailure(GraphQLClientException e) {
        if (e instanceof GraphQLSubscriptionException) {
            assert e.closeCode == 1006
        } else {
            assert e instanceof GraphQLTransportException
            assert e.timeout
            assert e.code == 'transport-timeout'
            assert e.message.contains('read-idle-timeout')
        }
    }

    void "a quiet subscription that the client closes after #key fails, and does not complete"() {
        given: "a server that sends one result and then nothing"
        def label = label()
        def limited = quietLimit(key)
        def seen = []

        when:
        Flux.from(limited.getBean(Clients).stub.subscribe(ticks(end: 'hang', count: 1), payload(label)))
                .doOnNext { seen << it }.blockLast(Duration.ofSeconds(20))

        then:
        def e = thrown(GraphQLClientException)
        assertIdleFailure(e)
        seen*.data() == [new Tick(1)]

        cleanup:
        limited.close()

        where:
        key << ['micronaut.http.services.stub.read-idle-timeout', 'micronaut.http.client.read-idle-timeout']
    }

    void "a quiet declarative subscription that the client closes fails too"() {
        given:
        def limited = quietLimit('micronaut.http.services.based.read-idle-timeout')

        when:
        Flux.from(limited.getBean(BasedTicks.Default).field(1, 'hang', label())).blockLast(Duration.ofSeconds(20))

        then:
        def e = thrown(GraphQLClientException)
        assertIdleFailure(e)

        cleanup:
        limited.close()
    }

    void "a server that closes the connection with 1000 within the idle timeout still completes the stream"() {
        given:
        def limited = quietLimit('micronaut.http.services.stub.read-idle-timeout')

        expect:
        collect(limited.getBean(Clients).stub.subscribe(ticks(end: 'close', count: 2), payload(label())))*.data() == [new Tick(1), new Tick(2)]

        cleanup:
        limited.close()
    }

    void "cancelling sends complete and closes the connection with 1000"() {
        given:
        def label = label()

        when:
        def results = Flux.from(clients.stub.subscribe(ticks(end: 'hang', count: 1), payload(label))).take(1).collectList().block(Duration.ofSeconds(10))
        def connection = StubSocket.connection(label)

        then:
        results*.data() == [new Tick(1)]
        connection.closed.get(5, TimeUnit.SECONDS) == 1000
        connection.received.last() == '{"id":"1","type":"complete"}'
    }

    void "cancelling before connection_ack closes the connection with 1000, sends no subscribe and signals nothing"() {
        given:
        def label = label()
        def subscription = new CompletableFuture<Subscription>()
        def signals = new java.util.concurrent.CopyOnWriteArrayList<String>()

        when: "the subscriber cancels while the server has not acknowledged the connection"
        clients.stub.subscribe(ticks(), [mode: 'silent'], { r -> r.header(StubSocket.HANDSHAKE_LABEL, label) } as java.util.function.Consumer).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { subscription.complete(s) }
            void onNext(GraphQLResponse<Tick> t) { signals << 'next' }
            void onError(Throwable t) { signals << 'error' }
            void onComplete() { signals << 'complete' }
        })
        // the server has seen the connection_init, so the client has a session that awaits the acknowledgement. The connection that the
        // server registered at the handshake is not enough: the client may still be completing its side of the handshake, and a cancel
        // in that window is the handshake cancel, which the last test covers
        new PollingConditions(timeout: 5, delay: 0.01).eventually {
            assert StubSocket.connections(label).size() == 1
            assert StubSocket.connection(label).received.size() == 1
        }
        subscription.get(5, TimeUnit.SECONDS).cancel()

        then:
        def connection = StubSocket.connection(label)
        connection.closed.get(5, TimeUnit.SECONDS) == 1000
        connection.received.every { !it.contains('"type":"subscribe"') }
        signals.isEmpty()
    }

    void "a message of #bytes bytes is delivered"() {
        when:
        def results = collect(clients.stub.subscribe(ticks(end: 'sized', count: 0, bytes: bytes), payload(label())).with {
            Flux.from(it).take(1)
        })

        then:
        results*.data() == [new Tick(1)]
        results[0].extensions().pad.size() > bytes - 200

        where:
        bytes << [65537, 1_000_000, 10 * 1024 * 1024]
    }

    // the floor of the core line does not apply the limit to a compressed message, and the test server compresses
    @IgnoreIf({ !VersionUtils.isAtLeastMicronautVersion('4.10.37') })
    void "a message over 10 MB fails the stream"() {
        when:
        collect(clients.stub.subscribe(ticks(end: 'sized', count: 0, bytes: 10 * 1024 * 1024 + 1), payload(label())))

        then: "the test server compresses its messages, so the client refuses the whole message, not a frame"
        def e = thrown(GraphQLSubscriptionException)
        e.closeCode == 1009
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

    void "a ping before connection_ack is answered with a pong, and the subscription proceeds after the acknowledgement"() {
        given:
        def label = label()

        when:
        def results = collect(clients.stub.subscribe(ticks(), payload(label, [mode: 'ping-first'])))
        def connection = StubSocket.connection(label)
        connection.closed.get(5, TimeUnit.SECONDS)

        then:
        results*.data() == [new Tick(1), new Tick(2), new Tick(3)]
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

    void "messages with another id are ignored: the stream carries only the results of its own id"() {
        given:
        def label = label()

        when:
        def results = collect(clients.stub.subscribe(ticks(end: 'foreign'), payload(label)))

        then:
        results*.data() == [new Tick(1), new Tick(2), new Tick(3)]
        results.every { it.errors().isEmpty() }
        closeCodeOf(label) == 1000
    }

    void "a next message without a payload fails the stream with decode-error and completes the operation"() {
        given:
        def label = label()

        when:
        collect(clients.stub.subscribe(ticks(end: 'next-no-payload'), payload(label)))

        then:
        def e = thrown(io.micronaut.graphql.tools.client.exceptions.GraphQLClientException)
        e.code == io.micronaut.graphql.tools.client.exceptions.GraphQLClientException.DECODE_ERROR
        closeCodeOf(label) == 1000
        StubSocket.connection(label).received.last() == '{"id":"1","type":"complete"}'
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

    void "the WebSocket endpoint is resolved against the path of the service"() {
        given:
        def label = label()

        when:
        collect(clients.prefixed.subscribe(ticks(count: 1), payload(label)))

        then:
        StubSocket.connection(label).path == '/api/subscriptions'
    }

    void "the handshake goes under the path of the service, for the default endpoint and for the endpoint of the annotation"() {
        given:
        def label = label()

        when:
        collect(client.subscribe(ticks(count: 1), payload(label)))

        then:
        StubSocket.connection(label).path == path

        where:
        client                    || path
        clients.basedDefault      || '/ws-base/graphql'
        clients.basedEndpoint     || '/ws-base/stream/graphql'
    }

    void "a declarative subscription sends the handshake under the path of the service, for the default endpoint and for the endpoint of the annotation"() {
        given:
        def label = label()

        when:
        collect(context.getBean(client).field(1, null, label))

        then:
        StubSocket.connection(label).path == path

        where:
        client                 || path
        BasedTicks.Default     || '/ws-base/graphql'
        BasedTicks.Endpoint    || '/ws-base/stream/graphql'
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
        // one result: the stub writes its results back to back, and a result that is still on its way when the client closes its socket
        // resets the connection, which can discard the close frame before the server reads it (see StubSocket)
        clients.stub.subscribe(ticks(end: 'hang', count: 1), payload(label)).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { s.request(Long.MAX_VALUE) }
            void onNext(GraphQLResponse<Tick> t) { signals << 'next'; throw new IllegalStateException('subscriber failed') }
            void onError(Throwable t) { signals << 'error' }
            void onComplete() { signals << 'complete' }
        })
        new PollingConditions(timeout: 5).eventually {
            assert StubSocket.connections(label).size() == 1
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

    void "cancelling while the handshake is in flight closes the socket once the handshake completes, and signals nothing"() {
        given: "a transport whose handshake completion is held until the test releases it"
        def label = label()
        def base = clients.stub
        def transport = base.@transport
        def handshakeStarted = new CompletableFuture<Boolean>()
        def handshakeCancelled = new CompletableFuture<Boolean>()
        def completion = new CompletableFuture<Runnable>()
        def heldTransport = java.lang.reflect.Proxy.newProxyInstance(
                io.micronaut.websocket.WebSocketClient.classLoader,
                [io.micronaut.websocket.WebSocketClient] as Class[],
                { proxy, method, args ->
                    if (method.name != 'connect' || args[0] != io.micronaut.graphql.tools.client.internal.ws.GraphQLWsEndpoint) {
                        return method.invoke(transport, args)
                    }
                    return { Subscriber handshake ->
                        method.invoke(transport, args).subscribe(new Subscriber<io.micronaut.graphql.tools.client.internal.ws.GraphQLWsEndpoint>() {
                            void onSubscribe(Subscription real) {
                                // the cancel is recorded, not forwarded: the handshake completes later, as a late completion of the transport
                                handshake.onSubscribe(new Subscription() {
                                    void request(long n) { real.request(n) }
                                    void cancel() { handshakeCancelled.complete(true) }
                                })
                                handshakeStarted.complete(true)
                            }
                            void onNext(io.micronaut.graphql.tools.client.internal.ws.GraphQLWsEndpoint endpoint) {
                                completion.complete({ handshake.onNext(endpoint) } as Runnable)
                            }
                            void onError(Throwable t) { handshake.onError(t) }
                            void onComplete() { handshake.onComplete() }
                        })
                    } as org.reactivestreams.Publisher
                } as java.lang.reflect.InvocationHandler)
        def client = new io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient(heldTransport, base.@codec,
                base.@scheduler, base.@ackTimeout, base.@idleTimeout, base.@maxPendingResults, base.@path)
        def subscription = new CompletableFuture<Subscription>()
        def signals = new java.util.concurrent.CopyOnWriteArrayList<String>()
        client.subscribe(ticks(), null, { r -> r.header(StubSocket.HANDSHAKE_LABEL, label) } as java.util.function.Consumer).subscribe(new Subscriber<GraphQLResponse<Tick>>() {
            void onSubscribe(Subscription s) { subscription.complete(s) }
            void onNext(GraphQLResponse<Tick> t) { signals << 'next' }
            void onError(Throwable t) { signals << 'error' }
            void onComplete() { signals << 'complete' }
        })

        when: "the subscriber cancels while the handshake is still in flight"
        handshakeStarted.get(5, TimeUnit.SECONDS)
        subscription.get(5, TimeUnit.SECONDS).cancel()

        then: "the cancel reaches the pending handshake and nothing is signalled"
        handshakeCancelled.get(5, TimeUnit.SECONDS)
        signals.isEmpty()

        when: "the handshake completes after the cancel"
        completion.get(5, TimeUnit.SECONDS).run()
        new spock.util.concurrent.PollingConditions(timeout: 5).eventually {
            assert StubSocket.connections(label).size() == 1
        }
        def connection = StubSocket.connection(label)

        then: "the client closes the socket with 1000, sends no connection_init and signals nothing"
        connection.closed.get(5, TimeUnit.SECONDS) == 1000
        connection.received.isEmpty()
        signals.isEmpty()
    }
}
