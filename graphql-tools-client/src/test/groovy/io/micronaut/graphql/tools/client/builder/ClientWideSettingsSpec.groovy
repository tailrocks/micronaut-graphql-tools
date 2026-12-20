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
package io.micronaut.graphql.tools.client.builder

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLClientAttributes
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.serde.ObjectMapper
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * The client-wide settings of the builder: a header on every call and a request customizer, with or without a session, on the
 * Netty transport and on the JDK transport. The order of one request is the client-wide headers, the client-wide customizer, the
 * headers of the session and then the customizer of the call, and each step replaces what the one before it set.
 */
class ClientWideSettingsSpec extends Specification {

    @Shared @AutoCleanup ScriptedGraphQLServer server = new ScriptedGraphQLServer()
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared @AutoCleanup DefaultJdkHttpClient jdkTransport
    @Shared List<GraphQLHttpClient.Managed> clients = []

    def setupSpec() {
        jdkTransport = JdkTransports.create(context, server.base(), new DefaultHttpClientConfiguration())
    }

    def cleanupSpec() {
        clients*.close()
    }

    def setup() {
        server.requests().clear()
    }

    private GraphQLHttpClient.Builder builder(String transport) {
        def builder = GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql")).objectMapper(mapper)
        transport == 'jdk' ? builder.httpClient(jdkTransport) : builder
    }

    private GraphQLHttpClient.Managed managed(GraphQLHttpClient.Builder builder) {
        GraphQLHttpClient.Managed client = builder.build()
        clients << client
        client
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('query Lookup { a }').operationName('Lookup').build()
    }

    private static Consumer<MutableHttpRequest<?>> setting(String name, String value) {
        { MutableHttpRequest<?> http -> http.headers.set(name, value) } as Consumer<MutableHttpRequest<?>>
    }

    private List<String> seen(String name) {
        server.last().get(name.toLowerCase(Locale.ROOT)) ?: []
    }

    void "a client-wide header is on a call of every variant on the #transport transport"() {
        given:
        def client = managed(builder(transport).header('X-Tenant', 'acme'))

        when:
        client.executeBlocking(query())
        def blocking = seen('X-Tenant')
        client.executeAsync(query()).get(5, TimeUnit.SECONDS)
        def async = seen('X-Tenant')
        Mono.from(client.execute(query())).block()
        def reactive = seen('X-Tenant')

        then:
        server.requests().size() == 3
        blocking == ['acme']
        async == ['acme']
        reactive == ['acme']

        where:
        transport << ['netty', 'jdk']
    }

    void "a client-wide header is on a call of a session on the #transport transport"() {
        given:
        def client = managed(builder(transport).header('X-Tenant', 'acme'))
        GraphQLSession session = client.newSession([(headers): 'x'] as Map)

        when:
        session.executeBlocking(query())

        then:
        seen('X-Tenant') == ['acme']
        seen('X-Other') == (headers == 'X-Other' ? ['x'] : [])

        where:
        [transport, headers] << [['netty', 'jdk'], ['X-Other', 'X-Unrelated']].combinations()
    }

    void "a header of the call wins over the session, which wins over the client-wide header: #description"() {
        given:
        def builder = builder('netty').header('X-Level', 'client')
        if (defaultSession) {
            builder.sessionHeaders(['X-Level': 'default-session'])
        }
        def client = managed(builder)
        def target = sessionHeaders == null ? client : client.newSession(sessionHeaders)

        when:
        target.executeBlocking(query(), callHeader == null ? null : setting('X-Level', callHeader))

        then:
        seen('X-Level') == [expected]

        where:
        description                         | defaultSession | sessionHeaders        | callHeader || expected
        'no session, nothing else'          | false          | null                  | null       || 'client'
        'no session, a header of the call'  | false          | null                  | 'call'     || 'call'
        'a session header'                  | false          | ['x-level': 'session'] | null      || 'session'
        'a session header and the call'     | false          | ['X-Level': 'session'] | 'call'    || 'call'
        'the default headers of a session'  | true           | [:]                   | null       || 'default-session'
        'the default headers and the call'  | true           | [:]                   | 'call'     || 'call'
        'the call, with no session headers' | false          | [:]                   | 'call'     || 'call'
        'an empty session'                  | false          | [:]                   | null       || 'client'
    }

    void "a client-wide header is replaced by name regardless of case, and a header of another name stays"() {
        given:
        def client = managed(builder('netty').header('X-Level', 'first').header('X-Other', 'kept').header('x-level', 'second'))

        when:
        client.executeBlocking(query())

        then:
        seen('X-Level') == ['second']
        seen('X-Other') == ['kept']
    }

    void "a client-wide header may replace the Accept header that the client sets"() {
        given:
        def client = managed(builder('netty').header('Accept', 'application/json'))

        when:
        client.executeBlocking(query())

        then:
        seen('Accept') == ['application/json']
    }

    void "a client-wide customizer runs before the customizer of the call, which sees what it set"() {
        given:
        def order = []
        def seenByCall = []
        def client = managed(builder('netty')
                .requestCustomizer({ MutableHttpRequest<?> http ->
                    order << 'client'
                    http.headers.set('X-Step', 'client')
                    http.headers.set('X-Client-Only', 'yes')
                } as Consumer<MutableHttpRequest<?>>))

        when:
        client.executeBlocking(query(), { MutableHttpRequest<?> http ->
            order << 'call'
            seenByCall << http.headers.get('X-Step')
            http.headers.set('X-Step', 'call')
        } as Consumer<MutableHttpRequest<?>>)

        then:
        order == ['client', 'call']
        seenByCall == ['client']
        seen('X-Step') == ['call']
        seen('X-Client-Only') == ['yes']
    }

    void "a client-wide customizer runs on a call without a customizer, and its headers win over the client-wide headers"() {
        given:
        def runs = 0
        def client = managed(builder('netty')
                .header('X-Level', 'header')
                .requestCustomizer({ MutableHttpRequest<?> http ->
                    runs++
                    http.headers.set('X-Level', 'customizer')
                } as Consumer<MutableHttpRequest<?>>))

        when:
        client.executeBlocking(query())
        client.executeAsync(query()).get(5, TimeUnit.SECONDS)

        then:
        runs == 2
        seen('X-Level') == ['customizer']
    }

    void "client-wide customizers added more than once run in the order in which they were added"() {
        given:
        def order = []
        def client = managed(builder('netty')
                .requestCustomizer({ MutableHttpRequest<?> http -> order << 'first' } as Consumer<MutableHttpRequest<?>>)
                .requestCustomizer({ MutableHttpRequest<?> http -> order << 'second' } as Consumer<MutableHttpRequest<?>>))

        when:
        client.executeBlocking(query())

        then:
        order == ['first', 'second']
    }

    void "the client-wide customizer runs before the headers of a session, and the session before the call"() {
        given:
        def client = managed(builder('netty').requestCustomizer(setting('X-Level', 'customizer')))
        def session = client.newSession(['X-Level': 'session'])

        when:
        session.executeBlocking(query())
        def withSession = seen('X-Level')
        session.executeBlocking(query(), setting('X-Level', 'call'))
        def withCall = seen('X-Level')

        then:
        withSession == ['session']
        withCall == ['call']
    }

    void "a client-wide customizer sees the operation of the call"() {
        given:
        def names = []
        def types = []
        def client = managed(builder('netty').requestCustomizer({ MutableHttpRequest<?> http ->
            names << http.getAttribute(GraphQLClientAttributes.OPERATION_NAME, String).orElse(null)
            types << http.getAttribute(GraphQLClientAttributes.OPERATION_TYPE, OperationType).orElse(null)
        } as Consumer<MutableHttpRequest<?>>))

        when:
        client.executeBlocking(query())

        then:
        names == ['Lookup']
        types == [OperationType.QUERY]
    }

    void "a client without client-wide settings sends no header that it did not set"() {
        given:
        def client = managed(builder('netty'))

        when:
        client.executeBlocking(query())

        then:
        seen('X-Tenant') == []
    }

    void "a header whose name is not an HTTP token or whose value has a control character or a character above U+00FF is refused when it is added"() {
        when:
        builder('netty').header(name, value)

        then:
        thrown(IllegalArgumentException)

        where:
        name       | value
        ''         | 'v'
        ' '        | 'v'
        null       | 'v'
        'X A'      | 'v'
        'X-A:'     | 'v'
        'X-A\r\nX-B' | 'v'
        'X-\u00e9'  | 'v'
        'X-A'      | null
        'X-A'      | 'v\r\nX-Injected: 1'
        'X-A'      | 'v\nX-Injected: 1'
        'X-A'      | 'v\rX-Injected: 1'
        'X-A'      | 'v\u0000'
        'X-A'      | '\u0001v'
        'X-A'      | 'v\u001b[0m'
        'X-A'      | 'v\u007f'
        'X-A'      | 'v\u0085'
        'X-A'      | 'price \u20ac5'
        'X-A'      | 'v\uD83D\uDE00'
    }

    void "the refusal of a header value names the code point and the index of the first character that it cannot carry"() {
        when:
        builder('netty').header('X-A', value)

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains(code)
        e.message.contains(index)

        where:
        value                 | code      | index
        'v\uD83D\uDE00'       | 'U+1F600' | 'index 1'
        'ab\u20ac'            | 'U+20AC'  | 'index 2'
        'a\u0085'             | 'U+0085'  | 'index 1'
    }

    void "a header value with a horizontal tab or a Latin-1 character is accepted when it is added"() {
        expect:
        builder('netty').header('X-A', "a\tb \u00e9") != null
    }

    void "the content type and the cookie are refused as client-wide headers, in any case, with the reason"() {
        when:
        builder('netty').header(name, 'v')

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains(reason)

        where:
        name           | reason
        'Content-Type' | 'content type of each call'
        'content-type' | 'content type of each call'
        'CONTENT-TYPE' | 'content type of each call'
        'Cookie'       | 'cookie jar of a session'
        'cookie'       | 'cookie jar of a session'
        'COOKIE'       | 'cookie jar of a session'
    }

    void "a header name with every kind of token character is accepted when it is added"() {
        expect:
        builder('netty').header("X-Tenant_1.a~b!#\$%&'*+^`|", 'acme') != null
    }

    void "a customizer and an observer that are null are refused when they are added"() {
        when:
        add.call(builder('netty'))

        then:
        thrown(NullPointerException)

        where:
        add << [
                { GraphQLHttpClient.Builder b -> b.requestCustomizer(null) },
                { GraphQLHttpClient.Builder b -> b.observer(null) },
        ]
    }

    void "a builder that predates the settings refuses them instead of ignoring them"() {
        given:
        def legacy = new LegacyBuilder()

        when:
        add.call(legacy)

        then:
        def e = thrown(UnsupportedOperationException)
        e.message.contains(name)

        where:
        name                | add
        'header'            | { GraphQLHttpClient.Builder b -> b.header('X-A', 'v') }
        'requestCustomizer' | { GraphQLHttpClient.Builder b -> b.requestCustomizer({} as Consumer) }
        'observer'          | { GraphQLHttpClient.Builder b -> b.observer(new RecordingObserver()) }
    }

    private static final class LegacyBuilder implements GraphQLHttpClient.Builder {

        GraphQLHttpClient.Builder endpoint(URI endpoint) { this }

        GraphQLHttpClient.Builder objectMapper(ObjectMapper objectMapper) { this }

        GraphQLHttpClient.Builder httpClient(io.micronaut.http.client.HttpClient httpClient) { this }

        GraphQLHttpClient.Builder sessionHeaders(Map<String, String> headers) { this }

        GraphQLHttpClient.Builder sessionClock(java.time.Clock clock) { this }

        GraphQLHttpClient.Managed build() { null }
    }
}
