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
import io.micronaut.context.ApplicationContext
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.io.ResourceResolver
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.Upload
import io.micronaut.graphql.tools.client.upload.UploadRequestSpec
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.serde.OperationRequest
import io.micronaut.http.HttpMethod
import io.micronaut.http.bind.DefaultRequestBinderRegistry
import io.micronaut.http.body.MessageBodyHandlerRegistry
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.LoadBalancer
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.http.client.jdk.JdkClientSslBuilder
import io.micronaut.http.client.jdk.cookie.DefaultCookieDecoder
import io.micronaut.http.codec.MediaTypeCodecRegistry
import io.micronaut.http.simple.SimpleHttpRequest
import io.micronaut.serde.ObjectMapper
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * A client that was closed sends nothing. Closing the JDK transport of Micronaut does not shut down the {@code java.net.http.HttpClient}
 * below it, so the transport alone does not stop a later call: the managed client refuses it before it reaches the transport, on every
 * call path, for a session as well, and whether it owns its transport or borrows it.
 */
class ClosedClientSpec extends Specification {

    @Shared AtomicInteger requests = new AtomicInteger()
    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared String base

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            requests.incrementAndGet()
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
        requests.set(0)
    }

    private HttpClient jdkTransport() {
        ConversionService conversion = context.getBean(ConversionService)
        new DefaultJdkHttpClient(LoadBalancer.fixed(URI.create(base)), null, new DefaultHttpClientConfiguration(), null, null, null,
                context.getBean(MediaTypeCodecRegistry), context.getBean(MessageBodyHandlerRegistry), new DefaultRequestBinderRegistry(conversion),
                null, conversion, new JdkClientSslBuilder(new ResourceResolver()), new DefaultCookieDecoder())
    }

    /** What the builder does for a client that owns its transport, with the transport that the test chooses. */
    private GraphQLHttpClient.Managed owning(HttpClient transport) {
        GraphQLHttpClientFactory.createManaged(transport, GraphQLCodec.create(mapper), "$base/graphql".toString(), '/graphql',
                CookieJar.Limits.DEFAULT, DefaultGraphQLHttpClient.EMPTY_OBSERVERS, null, [:], java.time.Clock.systemUTC(), false, transport, null)
    }

    private GraphQLHttpClient.Managed borrowing(HttpClient transport) {
        GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper).httpClient(transport).build()
    }

    private GraphQLHttpClient.Managed make(String transport) {
        switch (transport) {
            case 'JDK owned': return owning(jdkTransport())
            case 'JDK borrowed': return borrowing(jdkTransport())
            default: return built()
        }
    }

    private GraphQLHttpClient.Managed built() {
        GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper).build()
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ a }').build()
    }

    private static OperationDescriptor<Map, Map> descriptor() {
        new OperationDescriptor<Map, Map>() {
            String getName() { 'A' }
            OperationType getKind() { OperationType.QUERY }
            String getDocument() { 'query A { a }' }
            String getHash() { '0' * 64 }
            Map getVariables() { [:] }
            Argument<Map> getResultType() { Argument.of(Map) }
            String getRootField() { null }
        }
    }

    private static OperationRequest operationRequest() {
        new OperationRequest('query A { a }', 'A', OperationType.QUERY, HttpMethod.POST, [] as String[], [] as Argument<?>[], [] as Object[],
                Argument.of(Map))
    }

    private static void failsClosed(Closure<?> call) {
        Throwable failure
        try {
            def result = call.call()
            if (result instanceof CompletableFuture) {
                result.get()
            } else if (result instanceof Publisher) {
                Flux.from(result).blockLast()
            }
        } catch (ExecutionException e) {
            failure = e.cause
        } catch (Throwable e) {
            failure = e
        }
        assert failure instanceof IllegalStateException
        assert failure.message.toLowerCase().contains('closed')
    }

    /** One call of each path that the client has, as a closure of the client it runs on. */
    private static Map<String, Closure<?>> calls() {
        [
                'executeBlocking(request)'      : { GraphQLHttpClient c -> c.executeBlocking(query()) },
                'executeBlocking(descriptor)'   : { GraphQLHttpClient c -> c.executeBlocking(descriptor()) },
                'executeAsync(request)'         : { GraphQLHttpClient c -> c.executeAsync(query()) },
                'executeAsync(descriptor)'      : { GraphQLHttpClient c -> c.executeAsync(descriptor()) },
                'execute(request)'              : { GraphQLHttpClient c -> c.execute(query()) },
                'execute(descriptor)'           : { GraphQLHttpClient c -> c.execute(descriptor()) },
                'executeOperation'              : { GraphQLHttpClient c -> ((DefaultGraphQLHttpClient) c).executeOperation(operationRequest(), null, false, Outcome.RESPONSE, 0) },
                'executeOperationBlocking'      : { GraphQLHttpClient c -> ((DefaultGraphQLHttpClient) c).executeOperationBlocking(operationRequest(), null, false, Outcome.RESPONSE, 0) },
                'session.executeBlocking'       : { GraphQLHttpClient c -> c.newSession().executeBlocking(query()) },
                'session.executeAsync'          : { GraphQLHttpClient c -> c.newSession().executeAsync(query()) },
                'session.execute'               : { GraphQLHttpClient c -> c.newSession().execute(query()) },
                'session.executeBlocking(descriptor)': { GraphQLHttpClient c -> c.newSession().executeBlocking(descriptor()) },
        ]
    }

    void "after close, #path sends nothing and fails with IllegalStateException on #transport"() {
        given:
        def client = make(transport)
        assert client.executeBlocking(query()).data == [a: 1]
        assert requests.get() == 1

        when:
        client.close()
        failsClosed { calls()[path].call(client) }

        then:
        requests.get() == 1

        cleanup:
        client?.close()

        where:
        [transport, path] << [['JDK owned', 'JDK borrowed', 'Netty owned'], calls().keySet()].combinations()
    }

    /** A tracked stream that also counts the reads that it served. */
    static class CountingStream extends UploadRequestSpec.TrackedStream {
        int reads

        CountingStream(byte[] content) {
            super(content)
        }

        @Override
        int read(byte[] buffer, int offset, int length) throws IOException {
            reads++
            super.read(buffer, offset, length)
        }
    }

    void "after close, an upload stream is neither read nor closed and nothing is sent on #transport"() {
        given:
        def client = make(transport)
        assert client.executeBlocking(query()).data == [a: 1]
        def stream = new CountingStream('streamed'.bytes)
        def upload = GraphQLRequest.builder().document('mutation($file: Upload!) { upload(file: $file) }').operationType(OperationType.MUTATION)
                .variables([file: Upload.ofStream('s.txt', 'text/plain', stream, 8)]).build()

        when:
        client.close()
        failsClosed { client.executeBlocking(upload) }
        failsClosed { client.executeAsync(upload) }
        failsClosed { client.execute(upload) }
        failsClosed { client.newSession().executeBlocking(upload) }

        then:
        stream.reads == 0
        !stream.closed
        requests.get() == 1

        cleanup:
        client?.close()

        where:
        transport << ['JDK owned', 'JDK borrowed', 'Netty owned']
    }

    void "after close, a subscription request fails with IllegalStateException, not IllegalArgumentException, on #transport"() {
        given:
        def client = make(transport)
        client.close()
        def subscription = GraphQLRequest.builder().document('subscription { s }').operationType(OperationType.SUBSCRIPTION).build()

        expect:
        failsClosed { client.executeBlocking(subscription) }
        failsClosed { client.executeAsync(subscription) }
        failsClosed { client.execute(subscription) }
        failsClosed { client.newSession().executeBlocking(subscription) }
        requests.get() == 0

        where:
        transport << ['JDK owned', 'JDK borrowed', 'Netty owned']
    }

    void "a session created before the close fails after it"() {
        given:
        def client = owning(jdkTransport())
        def session = client.newSession()
        assert session.executeBlocking(query()).data == [a: 1]

        when:
        client.close()
        session.executeBlocking(query())

        then:
        thrown(IllegalStateException)
        requests.get() == 1
    }

    void "a blocking call after close throws IllegalStateException, not a transport failure"() {
        given:
        def client = built()
        client.close()

        when:
        client.executeBlocking(query())

        then:
        IllegalStateException e = thrown()
        e.message.contains('closed')
        requests.get() == 0
    }

    void "an asynchronous call after close returns a failed future instead of throwing"() {
        given:
        def client = built()
        client.close()

        when:
        CompletableFuture future = client.executeAsync(query())

        then:
        future.isCompletedExceptionally()
        requests.get() == 0

        when:
        future.get()

        then:
        ExecutionException e = thrown()
        e.cause instanceof IllegalStateException
    }

    void "close is idempotent on #transport"() {
        given:
        def client = make(transport)

        when:
        client.close()
        client.close()

        then:
        noExceptionThrown()

        where:
        transport << ['JDK owned', 'JDK borrowed', 'Netty owned']
    }

    void "a borrowed #name transport stays open and usable after the managed client closes"() {
        given:
        HttpClient transport = name == 'JDK' ? jdkTransport() : HttpClient.create(URI.create(base).toURL())
        def client = borrowing(transport)
        client.executeBlocking(query())

        when:
        client.close()
        def body = transport.toBlocking().retrieve(new SimpleHttpRequest<>(HttpMethod.GET, '/graphql', null), String)

        then:
        body == '{"data":{"a":1}}'
        requests.get() == 2
        // the JDK transport reports itself as not running at all times; the Netty transport reports whether it was stopped
        name == 'JDK' || transport.isRunning()

        cleanup:
        transport?.close()

        where:
        name << ['JDK', 'Netty']
    }
}
