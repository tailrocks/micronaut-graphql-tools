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
import io.micronaut.core.annotation.AnnotationMetadata
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.client.HttpClientRegistry
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * Pins that the JDK transport with the default settings of Micronaut hands a status outside the {@code HttpStatus} enum over as a value
 * instead of rejecting it, so a transport that starts rejecting such a status fails this spec.
 */
class JdkOutOfEnumStatusSpec extends Specification {

    static final int WAIT_SECONDS = 15

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared volatile int status = 200
    @Shared volatile String answerBody = '{"data":{"a":1}}'
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run(['test.jdk-transport': true])
    @Shared GraphQLHttpClient lenient
    @Shared GraphQLHttpClient strict

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            exchange.requestBody.readAllBytes()
            byte[] answer = answerBody.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.responseHeaders.add('Retry-After', '7')
            exchange.sendResponseHeaders(status, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        // the transport has the settings of Micronaut: exception-on-error-status is on
        def transport = context.getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA)
        assert transport instanceof DefaultJdkHttpClient
        assert transport.configuration.isExceptionOnErrorStatus()
        lenient = builder(transport).build()
        strict = builder(transport).failOnErrorStatus(true).build()
    }

    def cleanupSpec() {
        lenient.close()
        strict.close()
        server.stop(0)
    }

    private GraphQLHttpClient.Builder builder(transport) {
        GraphQLHttpClient.builder()
                .endpoint(URI.create("http://127.0.0.1:${server.address.port}/graphql"))
                .objectMapper(context.getBean(ObjectMapper))
                .httpClient(transport)
    }

    private Object outcome(GraphQLHttpClient client, int answer, String body) {
        status = answer
        answerBody = body
        try {
            return client.executeAsync(GraphQLRequest.builder().document('{ a }').build()).get(WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (ExecutionException e) {
            return e.cause
        }
    }

    void "a #answer answer with a GraphQL body is a value with its status and headers"() {
        when:
        def result = outcome(lenient, answer, '{"data":{"a":1}}')

        then:
        result.httpResponse().code() == answer
        result.httpResponse().headers.get('Retry-After') == '7'
        result.data().a == 1

        where:
        answer << [419, 499, 520, 523, 527, 599]
    }

    void "a #answer answer with a GraphQL body ends with the status when failOnErrorStatus is on"() {
        when:
        def result = outcome(strict, answer, '{"data":{"a":1}}')

        then:
        result instanceof GraphQLTransportException
        result.status == answer
        result.headers.get('Retry-After') == '7'

        where:
        answer << [419, 499, 520, 523, 527, 599]
    }

    void "a #answer answer with another body ends with the status, the headers and the body"() {
        when:
        def result = outcome(lenient, answer, 'Bad Gateway')

        then:
        result instanceof GraphQLTransportException
        result.status == answer
        result.headers.get('Retry-After') == '7'
        result.body == 'Bad Gateway'

        where:
        answer << [419, 499, 520, 523, 527, 599]
    }
}
