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
import java.util.function.BiFunction
import java.util.function.Consumer

/**
 * The transport that the standalone builder creates from an {@code HttpClientConfiguration}, on the Netty and on the JDK transport.
 * The managed client owns that transport and closes it, and the builder uses the configuration as given. Every call waits for a
 * bounded time, so a transport that never completes fails the spec instead of hanging it.
 */
class OwnedTransportSpec extends Specification {

    static final int WAIT_SECONDS = 15

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared AtomicInteger graphqlRequests = new AtomicInteger()
    @Shared AtomicInteger redirectTargetRequests = new AtomicInteger()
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
                    errors: '{"errors":[{"message":"overloaded"}]}',
                    data  : '{"data":{"a":1}}'
            ][kind]
            byte[] answer = (body ?: '').getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            if (status >= 300 && status < 400) {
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

    private static Consumer answering(int status, String kind) {
        { it.header('X-Status', status.toString()).header('X-Kind', kind) } as Consumer
    }

    /** Waits for the call for a bounded time and returns its value, or the exception it ended with. */
    private static Object outcome(GraphQLHttpClient client, int status, String kind) {
        try {
            return client.executeAsync(query(), answering(status, kind)).get(WAIT_SECONDS, TimeUnit.SECONDS)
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

    void "a configuration without an exception on an error status makes a #status answer with GraphQL errors a value on the #transport transport"() {
        given:
        def configuration = new DefaultHttpClientConfiguration()
        configuration.setExceptionOnErrorStatus(false)
        def client = built(builder(transport).httpClientConfiguration(configuration))

        when:
        def result = outcome(client, status, 'errors')

        then:
        !(result instanceof Throwable)
        result.httpResponse().code() == status
        result.errors()*.message() == ['overloaded']

        where:
        [transport, status] << [['netty', 'jdk'], [502, 503, 520, 599]].combinations()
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
}
