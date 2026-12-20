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
package example.executioninput

import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.HttpClient
import io.micronaut.json.JsonMapper
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.http.uri.UriBuilder
import spock.lang.Shared
import spock.lang.Specification

import java.net.http.WebSocket
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * One GraphQLExecutionInputContributor serves HTTP POST, HTTP GET, graphql-transport-ws and the Apollo graphql-ws protocol
 * alike (#1790): the contributor runs on the execution executor, inside the propagated context, and the resolvers read the
 * locale, execution id, root, local context and legacy context that it set. A real server and real clients.
 */
class ExecutionInputContributorSpec extends Specification {

    static final String QUERY = '{ inputLocale inputExecutionId inputRoot inputLocalContext inputLegacyContext }'

    @Shared EmbeddedServer transportWs
    @Shared EmbeddedServer apolloWs
    @Shared HttpClient client
    @Shared JsonMapper json

    void setupSpec() {
        transportWs = ApplicationContext.run(EmbeddedServer,
                ['micronaut.server.port': -1, 'graphql.graphql-ws.enabled': true], ExecutionInputFixtures.ENVIRONMENT)
        apolloWs = ApplicationContext.run(EmbeddedServer,
                ['micronaut.server.port': -1, 'graphql.graphql-apollo-ws.enabled': true], ExecutionInputFixtures.ENVIRONMENT)
        client = transportWs.applicationContext.createBean(HttpClient, transportWs.URL)
        json = transportWs.applicationContext.getBean(JsonMapper)
    }

    void cleanupSpec() {
        client?.close()
        transportWs?.close()
        apolloWs?.close()
    }

    private static Map expected(String transport, String path, String correlation) {
        [inputLocale      : 'fr-CA',
         inputExecutionId : correlation,
         inputRoot        : 'root-' + transport,
         inputLocalContext: 'local-executor-' + path,
         inputLegacyContext: 'legacy']
    }

    void "HTTP POST: the contributor sets the input on the execution executor, inside the request's context"() {
        when:
        def response = client.toBlocking().retrieve(HttpRequest.POST('/graphql', [query: QUERY]).header('X-Correlation-Id', 'corr-post'),
                Argument.mapOf(String, Object))

        then:
        response.errors == null
        response.data == expected('HTTP', '/graphql', 'corr-post')
    }

    void "HTTP GET: the same"() {
        when:
        def response = client.toBlocking().retrieve(HttpRequest.GET(UriBuilder.of('/graphql').queryParam('query', QUERY).build())
                .header('X-Correlation-Id', 'corr-get'), Argument.mapOf(String, Object))

        then:
        response.errors == null
        response.data == expected('HTTP', '/graphql', 'corr-get')
    }

    void "graphql-transport-ws: the contributor sees the upgrade request of the connection and sets the same values"() {
        when:
        def message = websocket(transportWs, 'graphql-transport-ws', 'subscribe', 'next', 'corr-ws', [QUERY]).first()

        then:
        message.payload.errors == null
        message.payload.data == expected('WEBSOCKET', '/graphql-ws', 'corr-ws')
    }

    void "Apollo graphql-ws: the same"() {
        when:
        def message = websocket(apolloWs, 'graphql-ws', 'start', 'data', 'corr-apollo', [QUERY]).first()

        then:
        message.payload.errors == null
        message.payload.data == expected('WEBSOCKET', '/graphql-ws', 'corr-apollo')
    }

    void "two operations on one connection each get their own contributor call"() {
        when:
        def messages = websocket(transportWs, 'graphql-transport-ws', 'subscribe', 'next', 'corr-two', ['{ inputCalls }', '{ inputCalls }'])
        def calls = messages.collect { it.payload.data.inputCalls }

        then:
        messages.every { it.payload.errors == null }
        calls[1] == calls[0] + 1
    }

    /**
     * Opens a connection with the sub-protocol and the correlation header, runs the queries one after the other as operations
     * 1, 2 and so on of that connection, and returns the first message of the result type of each.
     */
    private List<Map> websocket(EmbeddedServer server, String protocol, String startType, String resultType, String correlation,
                                List<String> queries) {
        BlockingQueue<String> received = new LinkedBlockingQueue<>()
        def listener = new WebSocket.Listener() {
            private final StringBuilder buffer = new StringBuilder()

            CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                buffer.append(data)
                if (last) {
                    received.add(buffer.toString())
                    buffer.setLength(0)
                }
                webSocket.request(1)
                null
            }
        }
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient()
        WebSocket socket = http.newWebSocketBuilder()
                .subprotocols(protocol)
                .header('X-Correlation-Id', correlation)
                .buildAsync(URI.create("ws://${server.host}:${server.port}/graphql-ws"), listener).get(10, TimeUnit.SECONDS)
        try {
            socket.sendText(json.writeValueAsString([type: 'connection_init']), true).get(10, TimeUnit.SECONDS)
            List<Map> results = []
            queries.eachWithIndex { String query, int index ->
                String id = String.valueOf(index + 1)
                socket.sendText(json.writeValueAsString([id: id, type: startType, payload: [query: query]]), true).get(10, TimeUnit.SECONDS)
                while (true) {
                    String text = received.poll(10, TimeUnit.SECONDS)
                    assert text != null: 'no ' + resultType + ' message within 10 seconds'
                    Map message = json.readValue(text, Map)
                    if (message.type == resultType && message.id == id) {
                        results << message
                        break
                    }
                }
            }
            return results
        } finally {
            try {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, 'done').get(10, TimeUnit.SECONDS)
            } finally {
                http.close()
            }
        }
    }
}
