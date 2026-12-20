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
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.bind.DefaultRequestBinderRegistry
import io.micronaut.http.body.MessageBodyHandlerRegistry
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.LoadBalancer
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.http.client.jdk.JdkClientSslBuilder
import io.micronaut.http.client.jdk.cookie.DefaultCookieDecoder
import io.micronaut.http.codec.MediaTypeCodecRegistry
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.function.Consumer

/**
 * The standalone builder with {@code failOnErrorStatus}, on the Netty transport and on the JDK transport: the same answer of the
 * server ends a call the same way on both.
 */
class FailOnErrorStatusSpec extends Specification {

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @Shared @AutoCleanup DefaultJdkHttpClient jdkTransport
    @Shared @AutoCleanup DefaultJdkHttpClient valueJdkTransport
    @Shared @AutoCleanup HttpClient valueNettyTransport
    @Shared Map<String, GraphQLHttpClient.Managed> strict = [:]
    @Shared Map<String, GraphQLHttpClient.Managed> lenient = [:]
    @Shared Map<String, GraphQLHttpClient.Managed> asValue = [:]

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            int status = exchange.requestHeaders.getFirst('X-Status') as int
            String kind = exchange.requestHeaders.getFirst('X-Kind')
            String body = [
                    plain    : 'Bad Gateway',
                    errors   : '{"errors":[{"message":"overloaded"}]}',
                    multiline: '{"errors":[{"message":"a\\nb\\r\\n\\tc\\u0007d  "},{"message":"second"}]}',
                    long     : '{"errors":[{"message":"' + ('x' * 400) + '"}]}',
                    data     : '{"data":{"a":1}}'
            ][kind]
            byte[] answer = body.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.responseHeaders.add('Retry-After', '7')
            exchange.sendResponseHeaders(status, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        String base = "http://127.0.0.1:${server.address.port}"
        ConversionService conversion = context.getBean(ConversionService)
        jdkTransport = new DefaultJdkHttpClient(LoadBalancer.fixed(URI.create(base)), null, new DefaultHttpClientConfiguration(), null, null,
                null, context.getBean(MediaTypeCodecRegistry), context.getBean(MessageBodyHandlerRegistry),
                new DefaultRequestBinderRegistry(conversion), null, conversion, new JdkClientSslBuilder(new ResourceResolver()),
                new DefaultCookieDecoder())
        def valueConfiguration = new DefaultHttpClientConfiguration()
        valueConfiguration.exceptionOnErrorStatus = false
        valueJdkTransport = new DefaultJdkHttpClient(LoadBalancer.fixed(URI.create(base)), null, valueConfiguration, null, null,
                null, context.getBean(MediaTypeCodecRegistry), context.getBean(MessageBodyHandlerRegistry),
                new DefaultRequestBinderRegistry(conversion), null, conversion, new JdkClientSslBuilder(new ResourceResolver()),
                new DefaultCookieDecoder())
        valueNettyTransport = HttpClient.create(URI.create(base).toURL(), valueConfiguration)
        asValue.jdk = builder(base).httpClient(valueJdkTransport).build()
        asValue.netty = builder(base).httpClient(valueNettyTransport).build()
        strict.jdk = builder(base).httpClient(jdkTransport).failOnErrorStatus(true).build()
        strict.netty = builder(base).failOnErrorStatus(true).build()
        lenient.jdk = builder(base).httpClient(jdkTransport).build()
        lenient.netty = builder(base).build()
    }

    def cleanupSpec() {
        server.stop(0)
        (strict.values() + lenient.values() + asValue.values())*.close()
    }

    private GraphQLHttpClient.Builder builder(String base) {
        GraphQLHttpClient.builder().endpoint(URI.create("$base/graphql")).objectMapper(mapper)
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ a }').build()
    }

    private static Consumer answering(int status, String kind) {
        { it.header('X-Status', status.toString()).header('X-Kind', kind) } as Consumer
    }

    void "a #status response with GraphQL errors fails a strict client on the #transport transport"() {
        when:
        strict[transport].executeBlocking(query(), answering(status, 'errors'))

        then:
        def e = thrown(GraphQLTransportException)
        e.code == 'transport-error'
        e.status == status
        !e.timeout
        e.headers.get('Retry-After') == '7'
        e.body == '{"errors":[{"message":"overloaded"}]}'
        e.message == "[transport-error] The server answered $status: the status is an error (failOnErrorStatus) and the body holds GraphQL errors: overloaded"

        where:
        [transport, status] << [['netty', 'jdk'], [400, 429, 500, 502, 503]].combinations()
    }

    void "a #status response with GraphQL errors is a value for a default client on the #transport transport"() {
        when:
        def response = lenient[transport].executeBlocking(query(), answering(status, 'errors'))

        then:
        response.httpResponse().code() == status
        response.errors()*.message() == ['overloaded']

        where:
        [transport, status] << [['netty', 'jdk'], [400, 503]].combinations()
    }

    void "a #status response is a value with its status on the #transport transport when exception-on-error-status is off"() {
        when:
        def response = asValue[transport].executeBlocking(query(), answering(status, 'errors'))

        then:
        response.httpResponse().code() == status
        response.httpResponse().headers.get('Retry-After') == '7'
        response.errors()*.message() == ['overloaded']

        where:
        [transport, status] << [['netty', 'jdk'], [520, 599]].combinations()
    }

    void "a #status response reaches the caller with its status on the Netty transport with the default settings of Micronaut"() {
        when:
        def response = lenient.netty.executeBlocking(query(), answering(status, 'errors'))

        then:
        response.httpResponse().code() == status
        response.errors()*.message() == ['overloaded']

        where:
        status << [520, 599]
    }

    void "a #status response that is not a GraphQL body reaches the caller with its status on the Netty transport with the default settings of Micronaut"() {
        when:
        lenient.netty.executeBlocking(query(), answering(status, 'plain'))

        then:
        def e = thrown(GraphQLTransportException)
        e.status == status
        e.body == 'Bad Gateway'

        where:
        status << [520, 599]
    }

    void "the status of a value outside the HttpStatus enum is read with code(), not getStatus(), on the #transport transport"() {
        when:
        def response = asValue[transport].executeBlocking(query(), answering(520, 'errors')).httpResponse()

        then:
        response.code() == 520

        when:
        response.getStatus()

        then:
        thrown(IllegalArgumentException)

        where:
        transport << ['netty', 'jdk']
    }

    void "the message of a strict failure holds the first error on one line, cut to a bound"() {
        when:
        strict.netty.executeBlocking(query(), answering(503, kind))

        then:
        def e = thrown(GraphQLTransportException)
        e.message == "[transport-error] The server answered 503: the status is an error (failOnErrorStatus) and the body holds GraphQL errors: $first"

        where:
        kind        | first
        'multiline' | 'a b c d'
        'long'      | 'x' * 256 + '...'
    }

    void "a strict failure carries the decoded response, and a lenient response gives the same failure through requireSuccessStatus on the #transport transport"() {
        when:
        strict[transport].executeBlocking(query(), answering(503, 'errors'))

        then:
        def strictFailure = thrown(GraphQLTransportException)
        strictFailure.response.errors()*.message() == ['overloaded']
        strictFailure.response.httpResponse().code() == 503

        when:
        lenient[transport].executeBlocking(query(), answering(503, 'errors')).requireSuccessStatus()

        then:
        def failure = thrown(GraphQLTransportException)
        failure.status == 503
        failure.headers.get('Retry-After') == '7'
        failure.body == '{"errors":[{"message":"overloaded"}]}'
        failure.response.errors()*.message() == ['overloaded']
        failure.message == strictFailure.message.replace('failOnErrorStatus', 'requireSuccessStatus')

        where:
        transport << ['netty', 'jdk']
    }

    void "requireSuccessStatus returns the response of a 200 status on the #transport transport"() {
        when:
        def ok = lenient[transport].executeBlocking(query(), answering(200, 'errors'))

        then:
        ok.successStatus
        ok.requireSuccessStatus().is(ok)

        where:
        transport << ['netty', 'jdk']
    }

    // the JDK transport rejects a status that HttpStatus does not define before the client sees it, so only the Netty transport takes this
    void "a 520 response is a value for a lenient client and fails through requireSuccessStatus"() {
        when:
        def other = lenient.netty.executeBlocking(query(), answering(520, 'errors'))

        then:
        other.httpResponse().code() == 520
        !other.successStatus

        when:
        other.requireSuccessStatus()

        then:
        def failure = thrown(GraphQLTransportException)
        failure.status == 520
        failure.response.errors()*.message() == ['overloaded']
    }

    void "a failure that is not a GraphQL body has no response"() {
        when:
        strict.netty.executeBlocking(query(), answering(502, 'plain'))

        then:
        def failure = thrown(GraphQLTransportException)
        failure.response == null
    }

    void "a strict failure whose body holds data and no errors says so"() {
        when:
        strict.netty.executeBlocking(query(), answering(503, 'data'))

        then:
        def e = thrown(GraphQLTransportException)
        e.message == '[transport-error] The server answered 503: the status is an error (failOnErrorStatus) and the body holds GraphQL data'
        e.body == '{"data":{"a":1}}'
    }

    void "a 200 response with GraphQL errors stays a value for a strict client on the #transport transport"() {
        when:
        def response = strict[transport].executeBlocking(query(), answering(200, 'errors'))

        then:
        response.httpResponse().code() == 200
        response.errors()*.message() == ['overloaded']

        where:
        transport << ['netty', 'jdk']
    }

    void "a 502 response that is not a GraphQL body is the same transport failure for both clients on the #transport transport"() {
        when:
        def failures = [strict, lenient].collect { clients ->
            try {
                clients[transport].executeBlocking(query(), answering(502, 'plain'))
                null
            } catch (GraphQLTransportException e) {
                e
            }
        }

        then:
        failures.every { it != null }
        failures*.message.unique() == ['[transport-error] The server answered 502: the body is not a GraphQL response']
        failures*.body.unique() == ['Bad Gateway']

        where:
        transport << ['netty', 'jdk']
    }

    void "a strict call ends with the same exception through the async variant on the #transport transport"() {
        when:
        strict[transport].executeAsync(query(), answering(503, 'errors')).get()

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof GraphQLTransportException
        e.cause.status == 503
        e.cause.headers.get('Retry-After') == '7'
        e.cause.body == '{"errors":[{"message":"overloaded"}]}'

        where:
        transport << ['netty', 'jdk']
    }

    void "a builder that predates failOnErrorStatus rejects it instead of ignoring it"() {
        given:
        def foreign = new GraphQLHttpClient.Builder() {
            GraphQLHttpClient.Builder endpoint(URI endpoint) { this }
            GraphQLHttpClient.Builder objectMapper(ObjectMapper objectMapper) { this }
            GraphQLHttpClient.Builder httpClient(HttpClient httpClient) { this }
            GraphQLHttpClient.Builder sessionHeaders(Map<String, String> headers) { this }
            GraphQLHttpClient.Builder sessionClock(java.time.Clock clock) { this }
            GraphQLHttpClient.Managed build() { null }
        }

        when:
        foreign.failOnErrorStatus(true)

        then:
        thrown(UnsupportedOperationException)
    }
}
