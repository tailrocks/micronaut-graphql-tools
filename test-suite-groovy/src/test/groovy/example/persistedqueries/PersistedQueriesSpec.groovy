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
package example.persistedqueries

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.uri.UriBuilder
import io.micronaut.json.JsonMapper
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.Specification

import java.net.http.WebSocket
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Automatic persisted queries over POST and over GET with a hash and no query, and an allow-list from a file and from a store bean of
 * the application (#1839), and the same rules on a {@code graphql-transport-ws} connection. A real server and real clients.
 */
class PersistedQueriesSpec extends Specification {

    static final String QUERY = '{ persistedHello }'
    static final String HASH = '29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41'
    static final String EXTENSIONS = '{"persistedQuery":{"version":1,"sha256Hash":"' + HASH + '"}}'

    private static EmbeddedServer start(String mode, String location, String... environments) {
        start([:], mode, location, environments)
    }

    private static EmbeddedServer start(Map<String, Object> extra, String mode, String location, String... environments) {
        Map<String, Object> properties = ['micronaut.server.port': -1, 'graphql.graphql-ws.enabled': true,
                                          'micronaut.graphql.tools.persisted-queries.mode': mode] + extra
        if (location != null) {
            properties['micronaut.graphql.tools.persisted-queries.location'] = location
        }
        ApplicationContext.run(EmbeddedServer, properties, environments)
    }

    private static String post(HttpClient client, String body) {
        client.toBlocking().retrieve(HttpRequest.POST('/graphql', body).contentType(MediaType.APPLICATION_JSON), String)
    }

    void "a client registers a query once and then sends its hash only"() {
        given:
        def server = start('apq', null, PersistedQueryFixtures.ENVIRONMENT)
        def client = server.applicationContext.createBean(HttpClient, server.URL)

        when:
        def unknown = post(client, '{"extensions":' + EXTENSIONS + '}')
        def registered = post(client, '{"query":"' + QUERY + '","extensions":' + EXTENSIONS + '}')
        def byHash = post(client, '{"extensions":' + EXTENSIONS + '}')
        def mismatch = post(client, '{"query":"{ persistedHello __typename }","extensions":' + EXTENSIONS + '}')

        then:
        unknown.contains('PERSISTED_QUERY_NOT_FOUND')
        !unknown.contains('"data"')
        registered.contains('"persistedHello":"world"')
        byHash.contains('"persistedHello":"world"')
        mismatch.contains('PERSISTED_QUERY_HASH_MISMATCH')

        cleanup:
        client?.close()
        server?.close()
    }

    void "a GET with the hash and no query reads the store"() {
        given:
        def server = start('apq', null, PersistedQueryFixtures.ENVIRONMENT)
        def client = server.applicationContext.createBean(HttpClient, server.URL)
        def uri = UriBuilder.of('/graphql').queryParam('extensions', EXTENSIONS).build().toString()

        when:
        def unknown = client.toBlocking().retrieve(HttpRequest.GET(uri), String)
        post(client, '{"query":"' + QUERY + '","extensions":' + EXTENSIONS + '}')
        def served = client.toBlocking().retrieve(HttpRequest.GET(uri), String)

        then:
        unknown.contains('PERSISTED_QUERY_NOT_FOUND')
        served.contains('"persistedHello":"world"')

        cleanup:
        client?.close()
        server?.close()
    }

    void "an allow-list from a file runs only its queries"() {
        given:
        def server = start('allow-list', 'classpath:persisted/allowed.json', PersistedQueryFixtures.ENVIRONMENT)
        def client = server.applicationContext.createBean(HttpClient, server.URL)

        when:
        def known = post(client, '{"extensions":' + EXTENSIONS + '}')
        def text = post(client, '{"query":"{ persistedHello __typename }"}')

        then:
        known.contains('"persistedHello":"world"')
        text.contains('PERSISTED_QUERY_NOT_ALLOWED')
        !text.contains('world')

        cleanup:
        client?.close()
        server?.close()
    }

    void "an allow-list from a store bean runs only its queries"() {
        given:
        def server = start('allow-list', null, PersistedQueryFixtures.ENVIRONMENT, PersistedQueryFixtures.STORE_ENVIRONMENT)
        def client = server.applicationContext.createBean(HttpClient, server.URL)

        when:
        def known = post(client, '{"extensions":' + EXTENSIONS + '}')
        def unknown = post(client, '{"query":"' + QUERY + '"}')

        then:
        known.contains('"persistedHello":"world"')
        unknown.contains('PERSISTED_QUERY_NOT_ALLOWED')

        cleanup:
        client?.close()
        server?.close()
    }

    void "an allow-list also judges a graphql-transport-ws operation: a hash runs, a text without a hash is an error message"() {
        given:
        def server = start('allow-list', 'classpath:persisted/allowed.json', PersistedQueryFixtures.ENVIRONMENT)
        def json = server.applicationContext.getBean(JsonMapper)

        when: 'the protocol requires a query member, so a hash travels with an empty one'
        def known = subscribe(server, json, '{"query":"","extensions":' + EXTENSIONS + '}')
        def refused = subscribe(server, json, '{"query":"' + QUERY + '"}')

        then:
        known.type == 'next'
        known.payload.data == [persistedHello: 'world']
        refused.type == 'error'
        refused.payload[0].extensions.code == 'PERSISTED_QUERY_NOT_ALLOWED'

        cleanup:
        server?.close()
    }

    void "an allow-list also judges an Apollo start operation, and a hash travels without a query member"() {
        given:
        // both protocols serve one path, so the Apollo one runs alone
        def server = start(['graphql.graphql-apollo-ws.enabled': true, 'graphql.graphql-ws.enabled': false], 'allow-list', 'classpath:persisted/allowed.json', PersistedQueryFixtures.ENVIRONMENT)
        def json = server.applicationContext.getBean(JsonMapper)

        when:
        def hashOnly = subscribe(server, json, '{"extensions":' + EXTENSIONS + '}', 'graphql-ws', 'start')
        def empty = subscribe(server, json, '{"query":"","extensions":' + EXTENSIONS + '}', 'graphql-ws', 'start')
        def refused = subscribe(server, json, '{"query":"' + QUERY + '"}', 'graphql-ws', 'start')

        then:
        hashOnly.type == 'data'
        hashOnly.payload.data == [persistedHello: 'world']
        empty.type == 'data'
        refused.type == 'error'

        cleanup:
        server?.close()
    }

    /** Opens a connection, runs one operation, and returns the first {@code next} or {@code error} message of it. */
    private static Map subscribe(EmbeddedServer server, JsonMapper json, String payload, String subprotocol = 'graphql-transport-ws', String startType = 'subscribe') {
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

            CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                received.add('{"type":"closed","code":' + statusCode + ',"reason":"' + reason + '"}')
                null
            }
        }
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient()
        WebSocket socket = http.newWebSocketBuilder()
                .subprotocols(subprotocol)
                .buildAsync(URI.create("ws://${server.host}:${server.port}/graphql-ws"), listener).get(10, TimeUnit.SECONDS)
        try {
            socket.sendText(json.writeValueAsString([type: 'connection_init']), true).get(10, TimeUnit.SECONDS)
            // the text is written by hand: the JSON mapper of the application leaves out the empty query that the protocol requires
            socket.sendText('{"id":"1","type":"' + startType + '","payload":' + payload + '}', true).get(10, TimeUnit.SECONDS)
            List<String> seen = []
            while (true) {
                String text = received.poll(10, TimeUnit.SECONDS)
                seen << text
                assert text != null: 'no next or error message within 10 seconds'
                Map message = json.readValue(text, Map)
                assert message.type != 'closed': 'the server closed the connection: ' + seen + ' after ' + payload
                if (message.type in ['next', 'data', 'error'] && message.id == '1') {
                    return message
                }
            }
        } finally {
            try {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, 'done').get(10, TimeUnit.SECONDS)
            } catch (ExecutionException ignored) {
                // the server may have closed the connection already, which is what the client wants
            } finally {
                http.close()
            }
        }
    }
}
