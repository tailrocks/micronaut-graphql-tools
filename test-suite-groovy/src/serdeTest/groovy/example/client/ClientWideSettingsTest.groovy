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
package example.client

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome
import io.micronaut.http.HttpHeaders
import io.micronaut.serde.ObjectMapper
import spock.lang.Specification

import java.util.concurrent.CopyOnWriteArrayList

class ClientWideSettingsTest extends Specification {

    def 'a builder client sends its settings on every call and observes each one'() {
        given:
        List<String> received = new CopyOnWriteArrayList<>()
        HttpServer server = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
        server.createContext('/graphql') { HttpExchange exchange -> answer(exchange, received) }
        server.start()
        ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
        URI endpoint = URI.create("http://localhost:${server.address.port}/graphql")

        // tag::client-wide-settings[]
        List<String> events = new CopyOnWriteArrayList<>()
        List<Long> durations = new CopyOnWriteArrayList<>()
        GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .objectMapper(mapper)
                .header('X-Tenant', 'books')
                .requestCustomizer { http -> http.headers.set('Authorization', 'Bearer client-token') }
                .observer(new GraphQLClientObserver() {
                    @Override
                    Object start(String operationName, OperationType operationType) {
                        // the token carries the start time to end
                        System.nanoTime()
                    }

                    @Override
                    void responseReceived(Object token, int status, HttpHeaders headers) {
                        events.add("$status retry-after=${headers.get('Retry-After')}".toString())
                    }

                    @Override
                    void end(Object token, String operationName, OperationType operationType, GraphQLClientOutcome outcome) {
                        durations.add(System.nanoTime() - (Long) token)
                        events.add("$operationName $outcome".toString())
                    }
                })
                .build()
        // end::client-wide-settings[]

        when:
        client.executeBlocking(GraphQLRequest.builder().document('query Lookup { a }').operationName('Lookup').build())
        def session = client.newSession(['X-Tenant': 'session'])
        session.executeBlocking(GraphQLRequest.builder().document('query Busy { a }').operationName('Busy').build()) { http ->
            http.headers.set('Authorization', 'Bearer call-token')
        }

        then:
        received == ['books bearer=client-token', 'session bearer=call-token']
        events == ['200 retry-after=null', 'Lookup SUCCESS', '503 retry-after=7', 'Busy ERROR']
        durations.size() == 2
        durations.every { it >= 0 }

        cleanup:
        client?.close()
        mapper?.close()
        server?.stop(0)
    }

    private static void answer(HttpExchange exchange, List<String> received) {
        try {
            String body = new String(exchange.requestBody.readAllBytes(), 'UTF-8')
            received.add("${exchange.requestHeaders.getFirst('X-Tenant')} bearer=${exchange.requestHeaders.getFirst('Authorization') - 'Bearer '}".toString())
            boolean busy = body.contains('query Busy')
            byte[] bytes = (busy ? '{"errors":[{"message":"busy"}]}' : '{"data":{"a":1}}').getBytes('UTF-8')
            exchange.responseHeaders.set('Content-Type', 'application/json')
            if (busy) {
                exchange.responseHeaders.set('Retry-After', '7')
            }
            exchange.sendResponseHeaders(busy ? 503 : 200, bytes.length)
            exchange.responseBody.write(bytes)
        } finally {
            exchange.close()
        }
    }
}
