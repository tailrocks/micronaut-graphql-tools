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
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome
import io.micronaut.http.HttpHeaders
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/**
 * The observers of a client from the builder: one start and one end for each call with its outcome, and the HTTP response in
 * between when the server answered, whatever its status.
 */
class ClientObserverSpec extends Specification {

    @Shared @AutoCleanup ScriptedGraphQLServer server = new ScriptedGraphQLServer()
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared List<AutoCloseable> closeables = []

    def cleanupSpec() {
        closeables*.close()
    }

    def setup() {
        server.requests().clear()
    }

    private HttpClient jdkTransport(String base, Duration readTimeout = null) {
        def configuration = new DefaultHttpClientConfiguration()
        if (readTimeout != null) {
            configuration.readTimeout = readTimeout
        }
        HttpClient transport = JdkTransports.create(context, base, configuration)
        closeables << transport
        transport
    }

    private GraphQLHttpClient.Builder builder(String transport, RecordingObserver observer, String base = server.base(),
                                              Duration readTimeout = null) {
        def builder = GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper).observer(observer)
        if (transport == 'jdk') {
            builder.httpClient(jdkTransport(base, readTimeout))
        } else if (readTimeout != null) {
            def configuration = new DefaultHttpClientConfiguration()
            configuration.readTimeout = readTimeout
            HttpClient netty = HttpClient.create(new URL(base), configuration)
            closeables << netty
            builder.httpClient(netty)
        }
        builder
    }

    private GraphQLHttpClient.Managed client(RecordingObserver observer, String transport = 'netty',
                                             Closure<GraphQLHttpClient.Builder> change = { it }) {
        GraphQLHttpClient.Managed client = change.call(builder(transport, observer)).build()
        closeables << client
        client
    }

    private static void assertTokensMatch(RecordingObserver observer, boolean responded) {
        assert observer.startedTokens().size() == 1
        assert observer.endedTokens().size() == 1
        assert observer.endedTokens()[0].is(observer.startedTokens()[0])
        assert responded ? (observer.responseTokens().size() == 1 && observer.responseTokens()[0].is(observer.startedTokens()[0]))
                : observer.responseTokens().isEmpty()
    }

    private static GraphQLRequest<Map<String, Object>> query(String name = 'Lookup') {
        GraphQLRequest.builder().document("query $name { a }").operationName(name).build()
    }

    private static Consumer<MutableHttpRequest<?>> kind(String kind) {
        { MutableHttpRequest<?> http -> http.header('X-Kind', kind) } as Consumer<MutableHttpRequest<?>>
    }

    void "a call that succeeds is started, answered and ended with success on the #transport transport"() {
        given:
        def observer = new RecordingObserver()

        when:
        def response = client(observer, transport).executeBlocking(query(), kind('ok'))

        then:
        response.data == [a: 1]
        observer.events() == ['start Lookup QUERY', 'response 200 token-200 null', 'end Lookup SUCCESS']
        assertTokensMatch(observer, true)

        where:
        transport << ['netty', 'jdk']
    }

    void "a response with GraphQL errors ends with an error, and its response was seen, on the #transport transport"() {
        given:
        def observer = new RecordingObserver()

        when:
        def response = client(observer, transport).executeBlocking(query(), kind('errors'))

        then:
        response.errors()*.message() == ['boom']
        observer.events() == ['start Lookup QUERY', 'response 200 token-200 null', 'end Lookup ERROR']
        assertTokensMatch(observer, true)

        where:
        transport << ['netty', 'jdk']
    }

    void "a #status response with a GraphQL body is seen with its headers and ends with an error on the #transport transport"() {
        given:
        def observer = new RecordingObserver()

        when:
        def response = client(observer, transport).executeBlocking(query(), kind(kind))

        then:
        response.httpResponse().code() == status
        observer.events() == ['start Lookup QUERY', "response $status token-$status $retryAfter".toString(), 'end Lookup ERROR']
        assertTokensMatch(observer, true)

        where:
        [transport, kind, status, retryAfter] << [['netty', 'jdk'], [['unavailable', 503, '7'], ['rejected', 400, '9']]].combinations()
                .collect { [it[0], *it[1]] }
    }

    void "a response that is not a GraphQL body fails the call, and its response was seen, on the #transport transport"() {
        given:
        def observer = new RecordingObserver()

        when:
        client(observer, transport).executeBlocking(query(), kind('bad-gateway'))

        then:
        def e = thrown(GraphQLTransportException)
        e.status == 502
        observer.events() == ['start Lookup QUERY', 'response 502 token-502 11', 'end Lookup ERROR']
        assertTokensMatch(observer, true)

        where:
        transport << ['netty', 'jdk']
    }

    void "an error status that the client turns into an exception is seen with its headers on the #transport transport"() {
        given:
        def observer = new RecordingObserver()

        when:
        client(observer, transport) { it.failOnErrorStatus(true) }.executeBlocking(query(), kind('unavailable'))

        then:
        thrown(GraphQLTransportException)
        observer.events() == ['start Lookup QUERY', 'response 503 token-503 7', 'end Lookup ERROR']
        assertTokensMatch(observer, true)

        where:
        transport << ['netty', 'jdk']
    }

    void "a connection failure ends with an error and no response was seen on the #transport transport"() {
        given:
        def observer = new RecordingObserver()
        int port
        try (def socket = new ServerSocket(0)) {
            port = socket.localPort
        }
        def refused = builder(transport, observer, "http://127.0.0.1:$port").build()
        closeables << refused

        when:
        refused.executeBlocking(query())

        then:
        def e = thrown(GraphQLTransportException)
        !e.timeout
        observer.events() == ['start Lookup QUERY', 'end Lookup ERROR']
        assertTokensMatch(observer, false)

        where:
        transport << ['netty', 'jdk']
    }

    void "a timeout ends with an error and no response was seen on the #transport transport"() {
        given:
        def observer = new RecordingObserver()
        def timed = builder(transport, observer, server.base(), Duration.ofMillis(200)).build()
        closeables << timed

        when:
        timed.executeBlocking(query(), kind('slow'))

        then:
        def e = thrown(GraphQLTransportException)
        e.timeout
        observer.events() == ['start Lookup QUERY', 'end Lookup ERROR']
        assertTokensMatch(observer, false)

        where:
        transport << ['netty', 'jdk']
    }

    void "a call of a session is observed too, and the observer sees the response before the call completes, on the #transport transport"() {
        given:
        def observer = new RecordingObserver()
        def session = client(observer, transport).newSession()

        when:
        session.executeBlocking(query('FromSession'), kind('unavailable'))

        then:
        observer.events() == ['start FromSession QUERY', 'response 503 token-503 7', 'end FromSession ERROR']
        assertTokensMatch(observer, true)

        where:
        transport << ['netty', 'jdk']
    }

    void "every observer sees every call, in the order in which they were added"() {
        given:
        def log = []
        def first = recorder('first', log)
        def second = recorder('second', log)
        def client = GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql")).objectMapper(mapper)
                .observer(first).observer(second).build()
        closeables << client

        when:
        client.executeAsync(query()).get(5, TimeUnit.SECONDS)

        then:
        log == ['first start', 'second start', 'first response', 'second response', 'first end', 'second end']
    }

    void "an observer that throws neither fails the call nor hides it from the others"() {
        given:
        def survivor = new RecordingObserver()
        def failing = new GraphQLClientObserver() {
            Object start(String name, OperationType type) { throw new IllegalStateException('start') }

            void responseReceived(Object token, int status, HttpHeaders headers) { throw new IllegalStateException('response') }

            void end(Object token, String name, OperationType type, GraphQLClientOutcome outcome) { throw new IllegalStateException('end') }
        }
        def throwing = new GraphQLClientObserver() {
            Object start(String name, OperationType type) { new Object() }

            void responseReceived(Object token, int status, HttpHeaders headers) { throw new IllegalStateException('response') }

            void end(Object token, String name, OperationType type, GraphQLClientOutcome outcome) { throw new IllegalStateException('end') }
        }
        def client = GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql")).objectMapper(mapper)
                .observer(failing).observer(throwing).observer(survivor).build()
        closeables << client

        when:
        def response = client.executeBlocking(query())

        then:
        response.data == [a: 1]
        survivor.events() == ['start Lookup QUERY', 'response 200 token-200 null', 'end Lookup SUCCESS']
    }

    void "a client-wide customizer that throws fails the call, and no observer saw it"() {
        given:
        def observer = new RecordingObserver()
        def client = client(observer, 'netty') { GraphQLHttpClient.Builder b ->
            b.requestCustomizer({ MutableHttpRequest<?> http -> throw new IllegalStateException('refused by the customizer') } as Consumer<MutableHttpRequest<?>>)
        }

        when:
        client.executeAsync(query()).get(5, TimeUnit.SECONDS)

        then:
        def failure = thrown(ExecutionException)
        failure.cause instanceof IllegalStateException
        failure.cause.message == 'refused by the customizer'
        observer.events() == []
        server.requests().isEmpty()
    }

    void "a call on a closed client fails, and no observer saw it"() {
        given:
        def observer = new RecordingObserver()
        def client = client(observer)
        client.close()

        when:
        client.executeAsync(query()).get(5, TimeUnit.SECONDS)

        then:
        def failure = thrown(ExecutionException)
        failure.cause instanceof IllegalStateException
        observer.events() == []
        server.requests().isEmpty()
    }

    void "an anonymous operation is observed without a name"() {
        given:
        def observer = new RecordingObserver()

        when:
        client(observer).executeBlocking(GraphQLRequest.builder().document('{ a }').build())

        then:
        observer.events().first() == 'start null QUERY'
    }

    void "a client without an observer is not observed and works as before"() {
        given:
        def client = GraphQLHttpClient.builder().endpoint(URI.create("${server.base()}/graphql")).objectMapper(mapper).build()
        closeables << client

        expect:
        client.executeBlocking(query()).data == [a: 1]
    }

    private static GraphQLClientObserver recorder(String name, List<String> log) {
        new GraphQLClientObserver() {
            Object start(String operation, OperationType type) { log << "$name start".toString(); new Object() }

            void responseReceived(Object token, int status, HttpHeaders headers) { log << "$name response".toString() }

            void end(Object token, String operation, OperationType type, GraphQLClientOutcome outcome) { log << "$name end".toString() }
        }
    }
}
