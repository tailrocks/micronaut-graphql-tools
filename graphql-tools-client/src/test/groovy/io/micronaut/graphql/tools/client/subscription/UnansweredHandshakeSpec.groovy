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
import io.micronaut.context.annotation.Requires
import io.micronaut.core.version.VersionUtils
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.MutableHttpRequest
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer

/**
 * A server that accepts the TCP connection and never answers the WebSocket upgrade: the sockets that the subscriptions of a client leave
 * open must stay bounded, on each supported Micronaut core.
 */
class UnansweredHandshakeSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])

    @AutoCleanup StallingRelay relay
    @AutoCleanup ApplicationContext application

    void "subscriptions to a server that never answers the upgrade leave a bounded number of sockets open"() {
        given: "two injected clients of one service, whose server answers no handshake on /stuck"
        relay = new StallingRelay(server.port)
        application = ApplicationContext.run([
                'spec.name': 'UnansweredHandshakeSpec',
                'micronaut.http.services.stalling.url': "http://localhost:${relay.port()}".toString(),
                'micronaut.graphql.tools.client.subscriptions.connection-ack-timeout': '300ms'])
        def clients = application.getBean(Clients)

        when: "50 subscriptions, one after the other, each of which fails"
        List<Throwable> failures = (1..50).collect { failureOf(clients.first) }

        then: "the sockets that stay open are bounded, and once the limit is reached a subscription fails without a socket"
        new PollingConditions(timeout: 10).eventually {
            assert relay.open() <= 17
        }
        failures[0] instanceof GraphQLConnectionTimeoutException
        if (VersionUtils.isAtLeastMicronautVersion('5.3.0')) {
            assert failures.every { it instanceof GraphQLConnectionTimeoutException }
            new PollingConditions(timeout: 10).eventually {
                assert relay.open() == 0
            }
        } else {
            assert relay.open() >= 16
            assert failures.last() instanceof GraphQLTransportException
            assert failures.last().message.contains("the GraphQL client 'stalling' at path /stuck")
            assert failures.last().message.contains('never answered')
            // another client of the same service is refused too
            assert failureOf(clients.second) instanceof GraphQLTransportException
        }

        and: "another endpoint of the same client still works"
        Flux.from(clients.first.subscribe(ticks())).collectList().block(Duration.ofSeconds(10)).size() == 3

        when: "the server closes the sockets that it never answered"
        relay.closeStalled()

        then: "the endpoint is tried again"
        new PollingConditions(timeout: 10).eventually {
            assert failureOf(clients.first) instanceof GraphQLConnectionTimeoutException
        }
    }

    private static Throwable failureOf(GraphQLWebSocketClient client) {
        try {
            Flux.from(client.subscribe(ticks(), null, { MutableHttpRequest<?> r -> r.uri(URI.create('/stuck')) } as Consumer))
                    .collectList().block(Duration.ofSeconds(10))
        } catch (RuntimeException e) {
            return e
        }
        throw new AssertionError('the subscription did not fail')
    }

    private static GraphQLRequest<Tick> ticks() {
        GraphQLRequest.builder(Tick).document('subscription Ticks($count: Int, $end: String) { ticks }').operationName('Ticks').variables([:]).build()
    }

    @Requires(property = 'spec.name', value = 'UnansweredHandshakeSpec')
    @Singleton
    static class Clients {
        @Inject @GraphQLClient(value = 'stalling', webSocketEndpoint = '/subscriptions') GraphQLWebSocketClient first
        @Inject @GraphQLClient(value = 'stalling', webSocketEndpoint = '/subscriptions') GraphQLWebSocketClient second
    }

    /** Relays each connection to the server, except a request for /stuck, which it reads and never answers. */
    private static final class StallingRelay implements AutoCloseable {
        private final ServerSocket listening = new ServerSocket(0, 100)
        private final List<Socket> stalled = new CopyOnWriteArrayList<>()
        private final List<Socket> sockets = new CopyOnWriteArrayList<>()
        private final Set<Socket> ended = Collections.synchronizedSet(new HashSet<Socket>())
        private final int target

        StallingRelay(int target) {
            this.target = target
            Thread.startDaemon {
                while (!listening.closed) {
                    try {
                        Socket client = listening.accept()
                        sockets << client
                        Thread.startDaemon { serve(client) }
                    } catch (IOException ignored) {
                        return
                    }
                }
            }
        }

        int port() {
            listening.localPort
        }

        /** The number of connections for /stuck that the client has not closed. */
        int open() {
            stalled.count { !ended.contains(it) } as int
        }

        void closeStalled() {
            stalled.each { it.close() }
        }

        private void serve(Socket client) {
            try {
                byte[] buffer = new byte[8192]
                int read = client.inputStream.read(buffer)
                if (read > 0 && new String(buffer, 0, read, StandardCharsets.ISO_8859_1).startsWith('GET /stuck ')) {
                    stalled << client
                    try {
                        while (client.inputStream.read(buffer) >= 0) {
                        }
                    } finally {
                        ended << client
                    }
                    return
                }
                Socket upstream = new Socket('localhost', target)
                sockets << upstream
                upstream.outputStream.write(buffer, 0, Math.max(read, 0))
                Thread.startDaemon { copy(upstream, client) }
                copy(client, upstream)
            } catch (IOException ignored) {
                // a side closed the connection
            }
        }

        private static void copy(Socket from, Socket to) {
            try {
                from.inputStream.transferTo(to.outputStream)
            } catch (IOException ignored) {
                // a side closed the connection
            } finally {
                to.close()
            }
        }

        @Override
        void close() {
            listening.close()
            sockets.each { it.close() }
        }
    }
}
