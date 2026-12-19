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
 * On the JDK transport with the default settings of Micronaut, a status outside the {@code HttpStatus} enum (520, 521 and 523 to 527 from an edge
 * proxy, 599) is rejected inside the transport, before the client sees the response. The call still ends with a
 * {@code GraphQLTransportException} that carries the status. Every call waits for a bounded time, so a transport that never completes
 * fails the spec instead of hanging it.
 */
class JdkRejectedStatusSpec extends Specification {

    static final int WAIT_SECONDS = 15

    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared volatile int status = 200
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run(['test.jdk-transport': true])
    @Shared GraphQLHttpClient client

    def setupSpec() {
        server.createContext('/graphql') { exchange ->
            exchange.requestBody.readAllBytes()
            byte[] answer = '{"data":{"a":1}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(status, answer.length)
            exchange.responseBody.write(answer)
            exchange.close()
        }
        server.start()
        // the transport has the settings of Micronaut: exception-on-error-status is on
        def transport = context.getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA)
        assert transport instanceof DefaultJdkHttpClient
        client = GraphQLHttpClient.builder()
                .endpoint(URI.create("http://127.0.0.1:${server.address.port}/graphql"))
                .objectMapper(context.getBean(ObjectMapper))
                .httpClient(transport)
                .build()
    }

    def cleanupSpec() {
        client.close()
        server.stop(0)
    }

    private Object outcome(int answer) {
        status = answer
        try {
            return client.executeAsync(GraphQLRequest.builder().document('{ a }').build()).get(WAIT_SECONDS, TimeUnit.SECONDS)
        } catch (ExecutionException e) {
            return e.cause
        }
    }

    void "a #answer answer reaches the caller with its status when the transport rejects it"() {
        when:
        def result = outcome(answer)

        then:
        result instanceof GraphQLTransportException
        result.status == answer
        result.message.contains('if exception-on-error-status is on for this client, set it to false to read such a response as a value')
        result.cause instanceof IllegalArgumentException

        where:
        answer << [419, 499, 520, 523, 527, 599]
    }
}
