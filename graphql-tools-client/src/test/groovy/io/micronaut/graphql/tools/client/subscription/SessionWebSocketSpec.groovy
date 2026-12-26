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
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.GraphQLSession.Cookie
import io.micronaut.graphql.tools.client.call.Clients as CallClients
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException
import io.micronaut.graphql.tools.client.internal.ws.SubscriptionTransports
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.time.Instant
import java.util.function.Consumer

/**
 * A subscription opened through a session: the handshake of the WebSocket carries the headers of the session and the cookies that match
 * the path of the handshake, as the session has them when the subscription starts.
 */
class SessionWebSocketSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared int port = server.port
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run([
            'micronaut.http.services.stub.url'                                   : "http://localhost:$port",
            'micronaut.http.services.based.url'                                  : "http://localhost:$port",
            'micronaut.http.services.based.path'                                 : '/ws-base/',
            'micronaut.graphql.tools.client.subscriptions.connection-ack-timeout': '30s',
    ])

    @Shared Clients clients = context.getBean(Clients)

    private static GraphQLRequest<Tick> ticks(Map variables = [:]) {
        GraphQLRequest.builder(Tick).document('subscription Ticks($count: Int, $end: String) { ticks }').operationName('Ticks').variables(variables).build()
    }

    private static List<GraphQLResponse<Tick>> collect(Publisher<GraphQLResponse<Tick>> publisher) {
        Flux.from(publisher).collectList().block(Duration.ofSeconds(10))
    }

    private static String label() {
        UUID.randomUUID().toString()
    }

    /** Subscribes through the session and returns what the handshake of that connection carried. */
    private static Map<String, String> handshakeOf(GraphQLSession session, Consumer customizer = null) {
        def label = label()
        collect(session.webSocket().subscribe(ticks(count: 1), [label: label], customizer))
        StubSocket.connection(label).headers
    }

    void "the handshake of a subscription through a session carries the headers of the session"() {
        given:
        def session = clients.stubHttp.newSession(['X-Tenant': 'acme'])
        session.setHeader('X-Region', 'eu')

        when:
        def headers = handshakeOf(session)

        then:
        headers['x-tenant'] == 'acme'
        headers['x-region'] == 'eu'
        headers['sec-websocket-protocol'] == 'graphql-transport-ws'
        headers['cookie'] == null
    }

    void "a header set on the session reaches the next subscription, and a connection that is open keeps the headers of its handshake"() {
        given:
        def session = clients.stubHttp.newSession(['X-Tenant': 'acme'])
        def client = session.webSocket()
        def first = label()
        def second = label()
        def third = label()

        when: "a subscription that stays open is started, then the session changes"
        def open = Flux.from(client.subscribe(ticks(count: 1, end: 'hang'), [label: first])).subscribe()
        new PollingConditions(timeout: 5, delay: 0.01).eventually {
            assert StubSocket.connections(first).size() == 1
        }
        session.setHeader('X-Tenant', 'globex')
        session.setHeader('X-Added', 'later')
        collect(client.subscribe(ticks(count: 1), [label: second]))
        session.setHeader('X-Tenant', null)
        collect(client.subscribe(ticks(count: 1), [label: third]))
        open.dispose()

        then:
        StubSocket.connection(first).headers['x-tenant'] == 'acme'
        StubSocket.connection(first).headers['x-added'] == null
        StubSocket.connection(second).headers['x-tenant'] == 'globex'
        StubSocket.connection(second).headers['x-added'] == 'later'
        StubSocket.connection(third).headers['x-tenant'] == null
        StubSocket.connection(third).headers['x-added'] == 'later'
    }

    void "the handshake carries the cookies of the session that match the path of the handshake, the longest path first"() {
        given:
        def session = clients.stubHttp.newSession([
                Cookie.of('root', '1'),
                Cookie.of('socket', '2', '/subscriptions'),
                Cookie.of('http', '3', '/graphql'),
                Cookie.of('other', '4', '/other'),
                Cookie.of('gone', '5').expiringAt(Instant.now().minus(Duration.ofMinutes(1))),
                Cookie.of('later', '6').expiringAt(Instant.now().plus(Duration.ofMinutes(10))),
        ])

        expect: "a cookie of the path of the HTTP endpoint is not sent to the WebSocket endpoint, as RFC 6265 says"
        handshakeOf(session)['cookie'] == 'socket=2; root=1; later=6'
        session.cookieHeader() == 'http=3; root=1; later=6'
    }

    void "the cookies of the path of a WebSocket endpoint that has a query string are on the handshake"() {
        given:
        def session = clients.queriedHttp.newSession([Cookie.of('socket', '1', '/subscriptions')])
        def label = label()

        when:
        collect(session.webSocket().subscribe(ticks(count: 1), [label: label]))

        then:
        StubSocket.connection(label).query == 'tenant=a'
        StubSocket.connection(label).headers['cookie'] == 'socket=1'
    }

    void "the cookies that a call stored are on the handshake, and the cookies that the session loses are not"() {
        given:
        def session = clients.stubHttp.newSession()
        session.addCookie(Cookie.of('sid', 'abc'))
        session.addCookie(Cookie.of('csrf', 'x', '/subscriptions'))

        expect:
        handshakeOf(session)['cookie'] == 'csrf=x; sid=abc'

        when:
        session.removeCookie('csrf')

        then:
        handshakeOf(session)['cookie'] == 'sid=abc'

        when:
        session.clearCookies()

        then:
        handshakeOf(session)['cookie'] == null
    }

    void "the cookies of a session under the path of the service are matched against the path of the handshake under it"() {
        given:
        def session = clients.basedHttp.newSession([
                Cookie.of('base', '1', '/ws-base'),
                Cookie.of('stream', '2', '/ws-base/stream'),
                Cookie.of('exact', '3', '/ws-base/stream/graphql'),
                Cookie.of('bare', '4', '/stream'),
        ])
        def label = label()

        when:
        collect(session.webSocket().subscribe(ticks(count: 1), [label: label]))

        then:
        StubSocket.connection(label).path == '/ws-base/stream/graphql'
        StubSocket.connection(label).headers['cookie'] == 'exact=3; stream=2; base=1'
    }

    void "a header of the call wins over a header of the session on the handshake, and a header that the call does not set stays"() {
        given:
        def session = clients.stubHttp.newSession(['X-Level': 'session', 'X-Keep': 'k'])

        when:
        def headers = handshakeOf(session, { http -> http.headers.set('X-Level', 'call') } as Consumer)

        then:
        headers['x-level'] == 'call'
        headers['x-keep'] == 'k'
    }

    void "the client of a session also subscribes without a payload and without a customizer"() {
        given:
        def session = clients.stubHttp.newSession(['X-Tenant': 'acme'])
        def label = label()

        when:
        def results = collect(session.webSocket().subscribe(ticks(count: 2, label: label)))

        then:
        results*.data() == [new Tick(1), new Tick(2)]
        StubSocket.connection(label).headers['x-tenant'] == 'acme'
    }

    void "a subscription through a session answers the pings of the server as any other subscription does"() {
        given:
        def session = clients.stubHttp.newSession(['X-Tenant': 'acme'])
        def label = label()

        when:
        def results = collect(session.webSocket().subscribe(ticks(count: 1), [label: label, mode: 'ping']))

        then:
        results*.data() == [new Tick(1)]
        new PollingConditions(timeout: 5, delay: 0.01).eventually {
            assert StubSocket.connection(label).received.any { it.contains('"type":"pong"') }
        }
    }

    void "the handshake to a server of the other subprotocol carries the session too, and the subscription ends with a subprotocol failure"() {
        given:
        def session = clients.legacyHttp.newSession(['X-Tenant': 'acme'])
        session.addCookie(Cookie.of('sid', 'abc'))

        when:
        collect(session.webSocket().subscribe(ticks(count: 1)))

        then:
        thrown(GraphQLSubprotocolException)
        new PollingConditions(timeout: 5, delay: 0.01).eventually {
            assert OtherSockets.Legacy.handshake()['x-tenant'] == 'acme'
            assert OtherSockets.Legacy.handshake()['cookie'] == 'sid=abc'
        }
    }

    void "a session of a client from the builder has no WebSocket transport, and says so"() {
        given:
        def client = GraphQLHttpClient.builder().endpoint(URI.create("http://localhost:$port/subscriptions"))
                .objectMapper(context.getBean(ObjectMapper)).build()

        when:
        client.newSession().webSocket()

        then:
        def e = thrown(IllegalStateException)
        e.message.contains('WebSocket')

        cleanup:
        client.close()
    }

    void "an injected client creates no WebSocket transport until a session asks for a WebSocket"() {
        given:
        def lazy = ApplicationContext.run(['micronaut.http.services.stub.url': "http://localhost:$port"])
        def http = lazy.getBean(CallClients).stub

        when:
        def session = http.newSession(['X-Tenant': 'acme'])
        session.setHeader('X-Region', 'eu')

        then:
        lazy.getActiveBeanRegistrations(SubscriptionTransports).isEmpty()

        when:
        session.webSocket()

        then:
        lazy.getActiveBeanRegistrations(SubscriptionTransports).size() == 1

        cleanup:
        lazy?.close()
    }
}
