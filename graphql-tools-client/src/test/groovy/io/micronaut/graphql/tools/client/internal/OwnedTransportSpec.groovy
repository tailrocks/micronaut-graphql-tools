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
package io.micronaut.graphql.tools.client.internal

import com.sun.net.httpserver.HttpServer
import io.micronaut.core.version.VersionUtils
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.HttpClientConfiguration
import io.micronaut.http.client.jdk.JdkHttpClientFactory
import io.micronaut.http.client.netty.NettyHttpClientFactory
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.function.BiFunction
import java.util.function.Consumer

/**
 * The transport that the standalone builder creates and owns, on the Netty and on the JDK transport: from an
 * {@code HttpClientConfiguration} that the caller gives, which the builder uses as given, and without one, when it does not follow a
 * redirect, because a redirect is an answer, not a second request. A status outside the {@code HttpStatus} enum (an edge proxy answers
 * 520 to 527, a gateway 599) reaches the client with its status, headers and body like any other error status. The managed client
 * closes the transport it owns. Every call waits for a bounded time, so a transport that never completes fails the spec instead of
 * hanging it.
 */
class OwnedTransportSpec extends Specification {

    static final int WAIT_SECONDS = 15

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared AtomicInteger graphqlRequests = new AtomicInteger()
    @Shared AtomicInteger redirectTargetRequests = new AtomicInteger()
    @Shared AtomicReference<String> redirectTargetStatusHeader = new AtomicReference<>()
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared String base
    List<GraphQLHttpClient.Managed> opened = []
    List<HttpClient> openedTransports = []

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            graphqlRequests.incrementAndGet()
            int status = exchange.requestHeaders.getFirst('X-Status') as int
            String kind = exchange.requestHeaders.getFirst('X-Kind')
            String body = [
                    plain : 'Edge error',
                    errors: '{"errors":[{"message":"overloaded"}]}',
                    data  : '{"data":{"a":1}}'
            ][kind]
            byte[] answer = (body ?: '').getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            if (status >= 300 && status < 400 && exchange.requestHeaders.getFirst('X-Location') != 'none') {
                exchange.responseHeaders.add('Location', "http://127.0.0.1:${server.address.port}/elsewhere")
            }
            exchange.sendResponseHeaders(status, answer.length == 0 ? -1 : answer.length)
            if (answer.length > 0) {
                exchange.responseBody.write(answer)
            }
            exchange.close()
        }
        server.createContext('/elsewhere') { exchange ->
            redirectTargetRequests.incrementAndGet()
            redirectTargetStatusHeader.set(exchange.requestHeaders.getFirst('X-Status'))
            byte[] answer = '{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.createContext('/slow') { exchange ->
            Thread.sleep(1500)
            byte[] answer = '{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    def cleanupSpec() {
        server.stop(0)
    }

    def setup() {
        graphqlRequests.set(0)
        redirectTargetRequests.set(0)
        redirectTargetStatusHeader.set(null)
    }

    def cleanup() {
        opened*.close()
        openedTransports*.close()
    }

    /** The factory of one transport implementation, so that a spec does not depend on which one the class path lists first. */
    private static BiFunction<URL, HttpClientConfiguration, HttpClient> factory(String transport) {
        { URL url, HttpClientConfiguration configuration ->
            transport == 'jdk' ? new JdkHttpClientFactory().createClient(url, configuration)
                    : new NettyHttpClientFactory().createClient(url, configuration)
        } as BiFunction
    }

    /** The standalone builder as an application uses it, with the transport implementation that the spec chooses. */
    private GraphQLHttpClient.Builder builder(String transport, String path = '/graphql') {
        new DefaultGraphQLHttpClientBuilder(factory(transport)).endpoint(URI.create("$base$path")).objectMapper(mapper)
    }

    private GraphQLHttpClient.Managed built(GraphQLHttpClient.Builder builder) {
        GraphQLHttpClient.Managed client = builder.build()
        opened << client
        client
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ a }').build()
    }

    private static Consumer answering(int status, String kind, String location = null) {
        { location == null ? it.header('X-Status', status.toString()).header('X-Kind', kind)
                : it.header('X-Status', status.toString()).header('X-Kind', kind).header('X-Location', location) } as Consumer
    }

    /** Waits for the call for a bounded time and returns its value, or the exception it ended with. */
    private static Object outcome(GraphQLHttpClient client, int status, String kind, String location = null) {
        try {
            return client.executeAsync(query(), answering(status, kind, location)).get(WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (ExecutionException e) {
            return e.cause
        }
    }

    void "the read timeout of the configuration is the timeout of the owned transport on the #transport transport"() {
        given:
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setReadTimeout(Duration.ofMillis(300))
        def client = built(builder(transport, '/slow').httpClientConfiguration(configuration))

        when:
        def result = outcome(client, 200, 'data')

        then:
        result instanceof GraphQLTransportException
        result.timeout

        where:
        transport << ['netty', 'jdk']
    }

    void "a configuration that follows redirects makes the owned transport follow them on the #transport transport"() {
        given:
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setFollowRedirects(true)
        def client = built(builder(transport).httpClientConfiguration(configuration))

        when:
        def result = outcome(client, 307, 'data')

        then:
        !(result instanceof Throwable)
        result.data() == [a: 1]
        redirectTargetRequests.get() == 1
        redirectTargetStatusHeader.get() == '307'

        where:
        transport << ['netty', 'jdk']
    }

    void "a configuration that does not follow redirects ends the call with the redirect status on the #transport transport"() {
        given:
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setFollowRedirects(false)
        configuration.setExceptionOnErrorStatus(false)
        def client = built(builder(transport).httpClientConfiguration(configuration))

        when:
        def result = outcome(client, 307, 'data')

        then:
        result instanceof GraphQLTransportException
        result.status == 307
        result.headers.get('Location') == "$base/elsewhere".toString()
        graphqlRequests.get() == 1
        redirectTargetRequests.get() == 0

        where:
        transport << ['netty', 'jdk']
    }

    void "a configuration without an exception on an error status gives the client the #status answer of the server on the #transport transport"() {
        given:
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setExceptionOnErrorStatus(false)
        def client = built(builder(transport).httpClientConfiguration(configuration))

        when:
        def value = outcome(client, status, 'errors')
        def failure = outcome(client, status, 'plain')

        then:
        (value instanceof GraphQLTransportException) == !graphqlBodyIsValue
        graphqlBodyIsValue ? value.httpResponse().code() == status && value.errors()*.message() == ['overloaded'] : value.status == status
        failure instanceof GraphQLTransportException
        failure.status == status
        failure.body == 'Edge error'

        where:
        [transport, status] << [['netty', 'jdk'], [401, 404, 429, 500, 502, 503, 520, 599]].combinations()
        graphqlBodyIsValue = status != 404
    }

    void "the owned transport is created from the configuration of the caller, which the builder does not change"() {
        given:
        def seen = []
        BiFunction<URL, HttpClientConfiguration, HttpClient> recording = { URL url, HttpClientConfiguration configuration ->
            seen << configuration
            factory('jdk').apply(url, configuration)
        } as BiFunction
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setReadTimeout(Duration.ofSeconds(7))
        def before = [configuration.exceptionOnErrorStatus, configuration.followRedirects, configuration.readTimeout]

        when:
        built(new DefaultGraphQLHttpClientBuilder(recording).endpoint(URI.create("$base/graphql")).objectMapper(mapper)
                .httpClientConfiguration(configuration))

        then:
        seen.size() == 1
        seen[0].is(configuration)
        [configuration.exceptionOnErrorStatus, configuration.followRedirects, configuration.readTimeout] == before
    }

    void "closing the managed client closes the transport that it created from a configuration, once"() {
        given:
        def closes = new AtomicInteger()
        BiFunction<URL, HttpClientConfiguration, HttpClient> counting = { URL url, HttpClientConfiguration configuration ->
            HttpClient real = factory(transport).apply(url, configuration)
            Proxy.newProxyInstance(HttpClient.classLoader, [HttpClient] as Class[]) { proxy, method, args ->
                if (method.name == 'close') {
                    closes.incrementAndGet()
                }
                try {
                    args == null ? method.invoke(real) : method.invoke(real, args)
                } catch (InvocationTargetException e) {
                    throw e.cause
                }
            } as HttpClient
        } as BiFunction
        def client = new DefaultGraphQLHttpClientBuilder(counting).endpoint(URI.create("$base/graphql")).objectMapper(mapper)
                .httpClientConfiguration(new DefaultHttpClientConfiguration()).build()

        expect:
        closes.get() == 0

        when:
        client.close()
        client.close()

        then:
        closes.get() == 1

        where:
        transport << ['netty', 'jdk']
    }

    void "a transport and a transport configuration together fail the build and create nothing"() {
        given:
        def created = new AtomicInteger()
        BiFunction<URL, HttpClientConfiguration, HttpClient> counting = { URL url, HttpClientConfiguration configuration ->
            created.incrementAndGet()
            factory('jdk').apply(url, configuration)
        } as BiFunction
        def transport = factory('jdk').apply(new URL(base), new DefaultHttpClientConfiguration())
        openedTransports << transport

        when:
        new DefaultGraphQLHttpClientBuilder(counting).endpoint(URI.create("$base/graphql")).objectMapper(mapper)
                .httpClient(transport).httpClientConfiguration(new DefaultHttpClientConfiguration()).build()

        then:
        def e = thrown(IllegalStateException)
        e.message.startsWith('Set either httpClient or httpClientConfiguration to build a GraphQLHttpClient, not both')
        created.get() == 0
    }

    void "the builder of GraphQLHttpClient builds a client that owns a transport from a configuration"() {
        given:
        def configured = built(GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper)
                .httpClientConfiguration(new DefaultHttpClientConfiguration()))

        expect:
        outcome(configured, 200, 'data').data() == [a: 1]
    }

    void "a builder that predates httpClientConfiguration rejects it instead of ignoring it"() {
        given:
        def foreign = new GraphQLHttpClient.Builder() {
            GraphQLHttpClient.Builder endpoint(URI endpoint) { this }
            GraphQLHttpClient.Builder objectMapper(ObjectMapper objectMapper) { this }
            GraphQLHttpClient.Builder httpClient(HttpClient httpClient) { this }
            GraphQLHttpClient.Builder sessionHeaders(Map<String, String> headers) { this }
            GraphQLHttpClient.Builder sessionClock(Clock clock) { this }
            GraphQLHttpClient.Managed build() { null }
        }

        when:
        foreign.httpClientConfiguration(new DefaultHttpClientConfiguration())

        then:
        thrown(UnsupportedOperationException)
    }

    void "a null configuration is rejected"() {
        when:
        GraphQLHttpClient.builder().httpClientConfiguration(null)

        then:
        thrown(NullPointerException)
    }

    private GraphQLHttpClient.Managed owned(String transport, boolean strict = false) {
        built(builder(transport).failOnErrorStatus(strict))
    }

    void "a #status answer with GraphQL errors is a value of the transport that the builder creates without a configuration on the #transport transport"() {
        when:
        def result = outcome(owned(transport), status, 'errors')

        then:
        !(result instanceof Throwable)
        result.httpResponse().code() == status
        result.errors()*.message() == ['overloaded']

        where:
        [transport, status] << [['netty', 'jdk'], [502, 520, 527, 599]].combinations()
    }

    void "a #status answer that is not GraphQL is a transport failure with its status and body on the #transport transport"() {
        when:
        def result = outcome(owned(transport), status, 'plain')

        then:
        result instanceof GraphQLTransportException
        result.status == status
        result.body == 'Edge error'

        where:
        [transport, status] << [['netty', 'jdk'], [502, 520, 527, 599]].combinations()
    }

    void "a #status redirect is an answer that the transport that the builder creates does not follow on the #transport transport"() {
        when:
        def result = outcome(owned(transport), status, 'data')

        then:
        result instanceof GraphQLTransportException
        result.status == status
        result.headers.get('Location') == "$base/elsewhere".toString()
        graphqlRequests.get() == 1
        redirectTargetRequests.get() == 0

        where:
        [transport, status] << [['netty', 'jdk'], [301, 302, 307, 308]].combinations()
    }

    void "the transport that the builder creates without a configuration is closed once by the client that owns it on the #transport transport"() {
        given:
        def closes = new AtomicInteger()
        BiFunction<URL, HttpClientConfiguration, HttpClient> counting = { URL url, HttpClientConfiguration configuration ->
            HttpClient real = factory(transport).apply(url, configuration)
            Proxy.newProxyInstance(HttpClient.classLoader, [HttpClient] as Class[]) { proxy, method, args ->
                if (method.name == 'close') {
                    closes.incrementAndGet()
                }
                try {
                    args == null ? method.invoke(real) : method.invoke(real, args)
                } catch (InvocationTargetException e) {
                    throw e.cause
                }
            } as HttpClient
        } as BiFunction
        def client = new DefaultGraphQLHttpClientBuilder(counting).endpoint(URI.create("$base/graphql")).objectMapper(mapper).build()

        when:
        client.close()
        client.close()

        then:
        closes.get() == 1

        where:
        transport << ['netty', 'jdk']
    }

    void "the builder of GraphQLHttpClient builds a client whose owned transport reads every status and follows no redirect"() {
        given:
        def defaulted = built(GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper))

        expect:
        outcome(defaulted, 200, 'data').data() == [a: 1]
        outcome(defaulted, 520, 'errors').httpResponse().code() == 520
        outcome(defaulted, 599, 'errors').httpResponse().code() == 599
        outcome(defaulted, 302, 'data') instanceof GraphQLTransportException
        redirectTargetRequests.get() == 0
    }

    void "a configuration with the defaults of Micronaut still gives the client the #status answer of the server on the #transport transport"() {
        given:
        def client = built(builder(transport).httpClientConfiguration(new DefaultHttpClientConfiguration()))

        when:
        def value = outcome(client, status, 'errors')
        def failure = outcome(client, status, 'plain')

        then:
        if (transport == 'jdk' && status > 511 && !VersionUtils.isAtLeastMicronautVersion('5.3.0')) {
            // core 5.2 rejects a status outside its enum on the JDK transport: the status is all that the client can keep
            [value, failure].each {
                assert it instanceof GraphQLTransportException
                assert it.status == status
                assert !it.body
            }
            return
        }
        (value instanceof GraphQLTransportException) == !graphqlBodyIsValue
        graphqlBodyIsValue ? value.httpResponse().code() == status && value.errors()*.message() == ['overloaded'] : value.status == status
        failure instanceof GraphQLTransportException
        failure.status == status
        failure.body == 'Edge error'

        where:
        [transport, status] << [['netty', 'jdk'], [401, 404, 429, 500, 502, 520, 599]].combinations()
        graphqlBodyIsValue = status != 404
    }

    void "a redirect without a Location header is a status that reaches the client on the #transport transport when the configuration follows redirects"() {
        given:
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setFollowRedirects(true)
        def client = built(builder(transport).httpClientConfiguration(configuration))

        when:
        def result = outcome(client, 302, 'plain', 'none')

        then:
        result instanceof GraphQLTransportException
        result.status == 302
        result.headers.get('Location') == null
        result.body == 'Edge error'
        !result.message.contains('Invalid redirection')
        graphqlRequests.get() == 1

        where:
        transport << ['netty', 'jdk']
    }
}
