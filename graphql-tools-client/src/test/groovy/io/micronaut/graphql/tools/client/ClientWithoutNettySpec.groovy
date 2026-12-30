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
package io.micronaut.graphql.tools.client

import com.sun.net.httpserver.HttpServer
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.declarative.BookClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.HttpMethod
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.serde.ObjectMapper
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.function.Supplier

/**
 * An application that has only the JDK HTTP client, and no Netty on its class path, reads an answer that is not 2xx: the status, the
 * headers and the body. The task `testWithoutNetty` runs this spec on such a class path; `test` and `testOnCoreFloor` leave it out.
 *
 * <p>A transport that throws for an error status decodes a JSON body first. Without Netty, Micronaut cannot do that for a body that is
 * not a JSON object, and the call then never ends; only the setting `exception-on-error-status` of the transport avoids it. The
 * transport that the builder creates has it off; a transport of the application has its own settings. Each call runs under a bound,
 * so that one that never ends fails its test.</p>
 */
class ClientWithoutNettySpec extends Specification {

    static final int WAIT_SECONDS = 15
    /** Runs the calls, so that a test stops waiting for a call that never ends. */
    static final ExecutorService CALLS = Executors.newCachedThreadPool()
    static final String ERRORS = '{"errors":[{"message":"boom"}]}'

    /** The bodies of an answer: the content type, the text, and the errors it holds when it is a GraphQL response. */
    static final Map<String, List> BODIES = [
            'GraphQL errors'         : ['application/json', ERRORS],
            'GraphQL response+json'  : ['application/graphql-response+json', ERRORS],
            'another JSON object'    : ['application/json', '{"message":"nope"}'],
            'a text'                 : ['text/plain', 'Bad Gateway'],
            'nothing, typed as JSON' : ['application/json', ''],
            'nothing, with no type'  : [null, ''],
    ]

    /** JSON bodies that Micronaut cannot read as its error type, which a transport that throws for the status fails on. */
    static final Map<String, List> ODD_BODIES = [
            'a JSON array'           : ['application/json', '["nope"]'],
            'a JSON string'          : ['application/json', '"nope"'],
            'a cut JSON object'      : ['application/json', '{"errors":['],
            'a page typed as JSON'   : ['application/json', '<html>Bad Gateway</html>'],
    ]

    static final Map<String, List> ALL_BODIES = BODIES + ODD_BODIES

    /** The calls that a client of the builder and a client of the application context both make. */
    static final List<String> WAYS = ['a blocking query', 'an asynchronous mutation', 'a reactive query', 'a GET query',
                                      'a generated operation', 'a session']

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared volatile int status = 200
    @Shared volatile List answer = BODIES['GraphQL errors']
    @Shared @AutoCleanup ApplicationContext context
    @Shared String url
    @Shared GraphQLHttpClient injected
    @Shared GraphQLHttpClient lax
    @Shared HttpClient transport
    @Shared GraphQLHttpClient.Managed borrowing
    @Shared GraphQLHttpClient.Managed built
    @Shared GraphQLHttpClient.Managed strict

    def setupSpec() {
        server.createContext('/') { exchange ->
            exchange.requestBody.readAllBytes()
            def (String type, String text) = answer
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8)
            if (type != null) {
                exchange.responseHeaders.add('Content-Type', type)
            }
            exchange.responseHeaders.add('Retry-After', '7')
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length)
            exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        url = "http://127.0.0.1:${server.address.port}"
        context = ApplicationContext.run(['spec': 'ClientWithoutNettySpec', 'micronaut.http.services.books.url': url,
                                          'micronaut.http.services.decl.url' : url,
                                          'micronaut.http.services.lax.url'  : url,
                                          'micronaut.http.services.lax.exception-on-error-status': false])
        injected = context.getBean(Injected).client
        lax = context.getBean(Injected).lax
        def configuration = new DefaultHttpClientConfiguration()
        configuration.exceptionOnErrorStatus = false
        transport = HttpClient.create(new URL(url), configuration)
        borrowing = builder().httpClient(transport).build()
        built = builder().build()
        strict = builder().failOnErrorStatus(true).build()
    }

    def cleanupSpec() {
        built?.close()
        strict?.close()
        borrowing?.close()
        transport?.close()
        CALLS.shutdownNow()
        server.stop(0)
    }

    private GraphQLHttpClient.Builder builder() {
        GraphQLHttpClient.builder()
                .endpoint(URI.create("$url/graphql"))
                .objectMapper(context.getBean(ObjectMapper))
    }

    private static GraphQLRequest.Builder<Map<String, Object>> request(String document) {
        GraphQLRequest.builder().document(document)
    }

    /** The result or the failure of a call, or the timeout of a call that did not end. */
    private Object call(GraphQLHttpClient client, String way) {
        def outcome = CompletableFuture.supplyAsync({ exchange(client, way) } as Supplier<Object>, CALLS)
        try {
            return outcome.get(WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (TimeoutException e) {
            return e
        }
    }

    /** Each way a call leaves the client over HTTP. */
    private Object exchange(GraphQLHttpClient client, String way) {
        try {
            switch (way) {
                case 'a blocking query':
                    return client.executeBlocking(request('{ a }').build())
                case 'an asynchronous mutation':
                    return client.executeAsync(request('mutation { a }').operationType(OperationType.MUTATION).build())
                            .get(WAIT_SECONDS, TimeUnit.SECONDS)
                case 'a reactive query':
                    return first(client.execute(request('{ a }').build())).get(WAIT_SECONDS, TimeUnit.SECONDS)
                case 'a GET query':
                    return client.executeBlocking(request('{ a }').httpMethod(HttpMethod.GET).build())
                case 'a generated operation':
                    return client.executeBlocking(new Books())
                case 'a session':
                    return client.newSession().executeBlocking(request('{ a }').build())
                case 'a declarative client':
                    return context.getBean(BookClient).bookResponse('7')
                case 'an upload':
                    return client.executeBlocking(request('mutation($f: Upload!) { a(f: $f) }')
                            .operationType(OperationType.MUTATION)
                            .variable('f', Upload.ofBytes('a.txt', 'text/plain', 'a'.getBytes(StandardCharsets.UTF_8)))
                            .build())
            }
            throw new IllegalArgumentException(way)
        } catch (ExecutionException e) {
            return e.cause
        } catch (RuntimeException e) {
            return e
        }
    }

    /** A GraphQL response of an error status is returned as a value; anything else ends with the status, the headers and the body. */
    private static void assertAnswer(Object result, int code, String text) {
        if (text == ERRORS && code != 404) {
            assert result instanceof GraphQLResponse: result
            assert result.errors()*.message() == ['boom']
            assert result.httpResponse().code() == code
            assert result.httpResponse().headers.get('Retry-After') == '7'
        } else {
            assert result instanceof GraphQLTransportException: result
            assert result.status == code
            assert result.headers.get('Retry-After') == '7'
            assert (result.body ?: '') == text
        }
    }

    private static CompletableFuture<Object> first(publisher) {
        def result = new CompletableFuture<Object>()
        publisher.subscribe(new Subscriber<Object>() {
            void onSubscribe(Subscription s) { s.request(1) }
            void onNext(Object value) { result.complete(value) }
            void onError(Throwable failure) { result.completeExceptionally(failure) }
            void onComplete() {}
        })
        result
    }

    void "the class path of this spec has no Netty"() {
        when:
        Class.forName('io.netty.buffer.ByteBuf', false, getClass().classLoader)

        then:
        thrown(ClassNotFoundException)
    }

    void "#way of a client of the builder reads a #code answer with #kind"() {
        given:
        status = code
        answer = ALL_BODIES[kind]

        when:
        def result = call(built, way)

        then:
        assertAnswer(result, code, ALL_BODIES[kind][1])

        where:
        [way, code, kind] << [WAYS, [400, 401, 404, 500, 520], ALL_BODIES.keySet() as List].combinations()
    }

    void "#way of an injected client reads a #code answer with #kind"() {
        given:
        status = code
        answer = BODIES[kind]

        when:
        def result = call(injected, way)

        then:
        assertAnswer(result, code, BODIES[kind][1])

        where:
        [way, code, kind] << [WAYS + ['a declarative client', 'an upload'], [400, 401, 404, 500], BODIES.keySet() as List].combinations()
    }

    void "a transport with exception-on-error-status off reads a #code answer with #kind (#client)"() {
        given:
        status = code
        answer = ALL_BODIES[kind]

        when:
        def result = call(client == 'of the application' ? lax : borrowing, 'a blocking query')

        then:
        assertAnswer(result, code, ALL_BODIES[kind][1])

        where:
        [client, code, kind] << [['of the application', 'given to the builder'], [400, 500, 520], ALL_BODIES.keySet() as List].combinations()
    }

    void "a status check of a #code answer with a GraphQL body ends with the status, the headers and the body"() {
        given:
        status = code
        answer = BODIES['GraphQL errors']

        when:
        strict.executeBlocking(request('{ a }').build())

        then:
        def e = thrown(GraphQLTransportException)
        e.status == code
        e.headers.get('Retry-After') == '7'
        e.body == ERRORS

        where:
        code << [400, 401, 500, 520]
    }

    @Singleton
    @Requires(property = 'spec', value = 'ClientWithoutNettySpec')
    static class Injected {
        @Inject @GraphQLClient(id = 'books') GraphQLHttpClient client
        @Inject @GraphQLClient(id = 'lax') GraphQLHttpClient lax
    }

    static final class Books implements OperationDescriptor<Map<String, Object>, String> {
        final String name = 'Books'
        final OperationType kind = OperationType.QUERY
        final String document = 'query Books { books }'
        final String hash = '0' * 64
        final Map<String, Object> variables = [:]
        final Argument<String> resultType = Argument.STRING
        final String rootField = 'books'
    }
}
