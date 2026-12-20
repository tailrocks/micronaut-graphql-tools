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
package io.micronaut.graphql.tools.client.call

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.builder.ScriptedGraphQLServer
import io.micronaut.graphql.tools.client.internal.DefaultGraphQLHttpClient
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpRequest
import io.micronaut.serde.ObjectMapper
import org.reactivestreams.Publisher
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * The headers of a live session, on a session of a client from the builder and on one of an injected client: a header set on the
 * session reaches the next call and not a call that was already sent, a call sees one whole set of headers while other threads change
 * them, and a header that a request cannot carry is refused.
 */
class SessionHeadersSpec extends Specification {

    @Shared @AutoCleanup ScriptedGraphQLServer server = new ScriptedGraphQLServer()
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run(['micronaut.http.services.scripted.url': server.base()])
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared SessionClients injected = context.getBean(SessionClients)
    @Shared List<GraphQLHttpClient.Managed> built = []

    def cleanupSpec() {
        built*.close()
    }

    def setup() {
        server.requests().clear()
    }

    private GraphQLHttpClient.Builder builder() {
        GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql")).objectMapper(mapper)
    }

    private GraphQLSession session(String flavor, Map<String, String> headers = [:]) {
        if (flavor == 'injected') {
            return injected.http.newSession(headers)
        }
        GraphQLHttpClient.Managed client = builder().build()
        built << client
        client.newSession(headers)
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('query Lookup { a }').operationName('Lookup').build()
    }

    private static Consumer<MutableHttpRequest<?>> setting(String name, String value) {
        { MutableHttpRequest<?> http -> http.headers.set(name, value) } as Consumer<MutableHttpRequest<?>>
    }

    private List<String> sentBy(GraphQLSession session, String name) {
        session.executeBlocking(query())
        server.last().get(name.toLowerCase(Locale.ROOT)) ?: []
    }

    void "a header set on a #flavor session is on the next call, and a later value replaces it"() {
        given:
        def session = session(flavor)

        expect:
        sentBy(session, 'X-Tenant') == []

        when:
        session.setHeader('X-Tenant', 'acme')

        then:
        sentBy(session, 'X-Tenant') == ['acme']

        when:
        session.setHeader('X-Tenant', 'globex')

        then:
        sentBy(session, 'X-Tenant') == ['globex']

        where:
        flavor << ['builder', 'injected']
    }

    void "a header set on a #flavor session reaches the async and the reactive variants of the next call"() {
        given:
        def session = session(flavor)
        session.setHeader('X-Tenant', 'acme')

        when:
        session.executeAsync(query()).get(5, TimeUnit.SECONDS)
        def async = server.last().get('x-tenant')
        Mono.from(session.execute(query())).block()
        def reactive = server.last().get('x-tenant')

        then:
        async == ['acme']
        reactive == ['acme']

        where:
        flavor << ['builder', 'injected']
    }

    void "a header of a #flavor session is replaced by name regardless of case, and a header of another name stays"() {
        given:
        def session = session(flavor, ['X-Tenant': 'acme', 'X-Region': 'eu'])

        when:
        session.setHeader('x-tenant', 'globex')

        then:
        sentBy(session, 'X-Tenant') == ['globex']
        sentBy(session, 'X-Region') == ['eu']
        session.getHeaders() == ['x-tenant': 'globex', 'X-Region': 'eu']

        where:
        flavor << ['builder', 'injected']
    }

    void "a null value removes the header of a #flavor session, and removing a header that is not there changes nothing"() {
        given:
        def session = session(flavor, ['X-Tenant': 'acme', 'X-Region': 'eu'])

        when:
        session.setHeader('x-TENANT', null)
        session.setHeader('X-Absent', null)

        then:
        sentBy(session, 'X-Tenant') == []
        sentBy(session, 'X-Region') == ['eu']
        session.getHeaders() == ['X-Region': 'eu']

        where:
        flavor << ['builder', 'injected']
    }

    void "a call in flight keeps the headers that it was sent with on a #flavor session, and the next call has the change"() {
        given:
        def session = session(flavor, ['X-Tenant': 'acme'])

        when: "a slow call is sent and the server has it"
        def inFlight = session.executeAsync(query(), setting('X-Kind', 'slow'))
        waitForRequests(1)
        session.setHeader('X-Tenant', 'globex')
        session.setHeader('X-Added', 'later')
        inFlight.get(10, TimeUnit.SECONDS)

        then: "what the server received is what the session had when the call was sent"
        server.requests().size() == 1
        server.requests()[0].get('x-tenant') == ['acme']
        server.requests()[0].get('x-added') == null

        and: "the next call has the change"
        sentBy(session, 'X-Tenant') == ['globex']
        sentBy(session, 'X-Added') == ['later']

        where:
        flavor << ['builder', 'injected']
    }

    void "a reactive call reads the headers of the session when it is subscribed, not when it is created"() {
        given:
        def session = session('builder', ['X-Tenant': 'acme'])
        def publisher = session.execute(query())

        when:
        session.setHeader('X-Tenant', 'globex')
        Mono.from(publisher).block()

        then:
        server.last().get('x-tenant') == ['globex']
    }

    void "a #kind call reads the headers and the cookies of the session after the client-wide customizer, at one point of the request"() {
        given: "a client-wide customizer that moves the session to its next state: first the header, then the cookie"
        def holder = new java.util.concurrent.atomic.AtomicReference<GraphQLSession>()
        GraphQLHttpClient.Managed client = builder().requestCustomizer({ MutableHttpRequest<?> http ->
            holder.get().setHeader('X-Token', 'b')
            holder.get().addCookie(GraphQLSession.Cookie.of('sid', 'b'))
        } as Consumer<MutableHttpRequest<?>>).build()
        built << client
        def session = client.newSession(['X-Token': 'a'], [GraphQLSession.Cookie.of('sid', 'a')])
        holder.set(session)

        when:
        send.call(session)

        then: "the request carries the state that the customizer left, not the header of one state with the cookie of another"
        server.last().get('x-token') == ['b']
        server.last().get('cookie') == ['sid=b']

        and: "the next call starts from that state"
        session.getHeaders() == ['X-Token': 'b']
        session.cookieHeader() == 'sid=b'

        where:
        kind       | send
        'blocking' | { GraphQLSession s -> s.executeBlocking(query()) }
        'async'    | { GraphQLSession s -> s.executeAsync(query()).get(10, TimeUnit.SECONDS) }
        'reactive' | { GraphQLSession s -> Mono.from(s.execute(query())).block() }
    }

    void "a header of the call wins over a header of the session, which wins over a client-wide header"() {
        given:
        GraphQLHttpClient.Managed client = builder().header('X-Level', 'client').build()
        built << client
        def session = client.newSession()

        when:
        session.executeBlocking(query())

        then:
        server.last().get('x-level') == ['client']

        when:
        session.setHeader('X-Level', 'session')
        session.executeBlocking(query())

        then:
        server.last().get('x-level') == ['session']

        when:
        session.executeBlocking(query(), setting('X-Level', 'call'))

        then:
        server.last().get('x-level') == ['call']

        when: "the header of the session is removed"
        session.setHeader('X-Level', null)
        session.executeBlocking(query())

        then: "the client-wide header is back"
        server.last().get('x-level') == ['client']
    }

    void "the headers of a #flavor session are a snapshot in the order in which they were set"() {
        given:
        def session = session(flavor, ['X-A': '1'])

        when:
        def before = session.getHeaders()
        session.setHeader('X-B', '2')
        session.setHeader('X-C', '3')
        def after = session.getHeaders()

        then:
        before == ['X-A': '1']
        after == ['X-A': '1', 'X-B': '2', 'X-C': '3']
        after.keySet() as List == ['X-A', 'X-B', 'X-C']

        when:
        after.put('X-D', '4')

        then:
        thrown(UnsupportedOperationException)
        session.getHeaders() == ['X-A': '1', 'X-B': '2', 'X-C': '3']

        where:
        flavor << ['builder', 'injected']
    }

    void "the default session headers of the builder are the first headers of a session"() {
        given:
        GraphQLHttpClient.Managed client = builder().sessionHeaders(['X-Default': 'd']).build()
        built << client
        def session = client.newSession(['X-Own': 'o'])

        when:
        session.setHeader('X-Default', 'changed')

        then:
        session.getHeaders() == ['X-Default': 'changed', 'X-Own': 'o']
        client.newSession().getHeaders() == ['X-Default': 'd']
    }

    void "a header set on a session is not seen by the session that started it or by one that it started"() {
        given:
        def first = session('builder')
        def second = first.newSession()

        when:
        first.setHeader('X-Tenant', 'acme')

        then:
        sentBy(second, 'X-Tenant') == []
        second.getHeaders().isEmpty()

        when:
        second.setHeader('X-Tenant', 'globex')

        then:
        first.getHeaders() == ['X-Tenant': 'acme']
        sentBy(first, 'X-Tenant') == ['acme']
    }

    void "a #flavor session refuses a header whose name or value a request cannot carry, and keeps what it had"() {
        given:
        def session = session(flavor, ['X-Keep': 'k'])

        when:
        session.setHeader(name, value)

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains(reason)
        session.getHeaders() == ['X-Keep': 'k']

        where:
        [flavor, name, value, reason] << [['builder', 'injected'], [
                ['',             'v',                  'HTTP token'],
                [' ',            'v',                  'HTTP token'],
                [null,           'v',                  'HTTP token'],
                [null,           null,                 'HTTP token'],
                ['X A',          'v',                  'HTTP token'],
                ['X-A:',         'v',                  'HTTP token'],
                ['X-A\r\nX-B',   'v',                  'HTTP token'],
                ['X-é',     'v',                  'HTTP token'],
                ['X-A',          'v\r\nX-Injected: 1', 'U+000D at index 1'],
                ['X-A',          'v\nX-Injected: 1',   'U+000A at index 1'],
                ['X-A',          'v\u0000',            'U+0000 at index 1'],
                ['X-A',          '\u0001v',            'U+0001 at index 0'],
                ['X-A',          'v\u007f',            'U+007F at index 1'],
                ['X-A',          'v\u0085',            'U+0085 at index 1'],
                ['X-A',          'price €5',      'U+20AC at index 6'],
                ['X-A',          'v😀',      'U+1F600 at index 1'],
                ['Content-Type', 'text/plain',         'content type of each call'],
                ['content-type', 'text/plain',         'content type of each call'],
                ['CONTENT-TYPE', null,                 'content type of each call'],
                ['Cookie',       'a=1',                'cookies'],
                ['cookie',       'a=1',                'cookies'],
                ['COOKIE',       null,                 'cookies'],
        ]].combinations().collect { f, row -> [f, row[0], row[1], row[2]] }
    }

    void "a header value with a horizontal tab or a Latin-1 character, and a name of every token character, are accepted"() {
        given:
        def session = session('builder')

        when:
        session.setHeader("X-Tenant_1.a~b!#\$%&'*+^`|", "a\tb é")

        then:
        session.getHeaders().size() == 1
    }

    void "a session that predates the header API refuses it instead of ignoring it"() {
        given:
        GraphQLSession legacy = Proxy.newProxyInstance(getClass().classLoader, [GraphQLSession] as Class[], { proxy, method, args ->
            method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null
        } as InvocationHandler) as GraphQLSession

        when:
        call.call(legacy)

        then:
        def e = thrown(UnsupportedOperationException)
        e.message.contains(name)

        where:
        name           | call
        'setHeader'    | { GraphQLSession s -> s.setHeader('X-A', 'v') }
        'getHeaders'   | { GraphQLSession s -> s.getHeaders() }
        'cookieHeader' | { GraphQLSession s -> s.cookieHeader() }
        'webSocket'    | { GraphQLSession s -> s.webSocket() }
    }

    void "calls that run while other threads change the headers each see one set of headers that the session had"() {
        given: "a client over a transport that records the headers of each request and fails the call"
        def seen = new ConcurrentLinkedQueue<Map<String, String>>()
        def transport = Proxy.newProxyInstance(getClass().classLoader, [io.micronaut.http.client.HttpClient] as Class[], { proxy, method, args ->
            if (method.name == 'exchange') {
                Map<String, String> headers = [:]
                ((HttpRequest) args[0]).headers.forEach { name, values ->
                    if (name.toLowerCase(Locale.ROOT).startsWith('x-state-')) {
                        headers[name.toLowerCase(Locale.ROOT)] = values.first()
                    }
                }
                seen << headers
                return { Subscriber s ->
                    s.onSubscribe({ } as Subscription)
                    s.onError(new IOException('no server'))
                } as Publisher
            }
            if (method.name == 'toString') {
                return 'recording transport'
            }
            if (method.name == 'hashCode') {
                return 1
            }
            if (method.name == 'equals') {
                return proxy.is(args[0])
            }
            throw new UnsupportedOperationException(method.name)
        } as InvocationHandler) as io.micronaut.http.client.HttpClient
        def client = new DefaultGraphQLHttpClient(transport, GraphQLCodec.create(mapper), '/graphql', '/graphql')
        GraphQLSession session = client.newSession()

        and: "the writer script, which is the same for every run: each step sets or removes one of six headers"
        def random = new Random(1800L)
        def model = new TreeMap<String, String>()
        def valid = ConcurrentHashMap.newKeySet()
        valid << [:]
        def readers = 4
        def callsPerReader = 1500
        def finished = new AtomicBoolean()
        def views = new ConcurrentLinkedQueue<Map<String, String>>()

        when:
        def writer = Thread.start {
            int step = 0
            while (!finished.get()) {
                def name = "x-state-${random.nextInt(6)}".toString()
                if (random.nextInt(3) == 0) {
                    model.remove(name)
                    valid << new HashMap<>(model)
                    session.setHeader(name, null)
                } else {
                    model[name] = "v${step++}".toString()
                    valid << new HashMap<>(model)
                    session.setHeader(name, model[name])
                }
                Thread.onSpinWait()
            }
        }
        def threads = (1..readers).collect {
            Thread.start {
                callsPerReader.times {
                    session.executeAsync(query())
                    views << lowerCased(session.getHeaders())
                }
            }
        }
        threads*.join(60_000)
        finished.set(true)
        writer.join(10_000)

        then: "the threads ended, and every call and every snapshot is a state that the session had"
        threads.every { !it.alive }
        !writer.alive
        seen.size() == readers * callsPerReader
        views.size() == readers * callsPerReader
        seen.findAll { !valid.contains(it) }.isEmpty()
        views.findAll { !valid.contains(it) }.isEmpty()
        valid.size() > 100
    }

    private static Map<String, String> lowerCased(Map<String, String> headers) {
        Map<String, String> copy = [:]
        headers.each { name, value -> copy[name.toLowerCase(Locale.ROOT)] = value }
        copy
    }

    private void waitForRequests(int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (server.requests().size() < count) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("The server received " + server.requests().size() + " requests, not " + count)
            }
            Thread.sleep(5)
        }
    }
}
