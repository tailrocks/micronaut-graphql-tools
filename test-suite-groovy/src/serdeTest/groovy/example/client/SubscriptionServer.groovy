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

import io.micronaut.http.HttpRequest
import io.micronaut.serde.ObjectMapper
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import io.micronaut.websocket.annotation.OnClose
import io.micronaut.websocket.annotation.OnMessage
import io.micronaut.websocket.annotation.OnOpen
import io.micronaut.websocket.annotation.ServerWebSocket

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A synthetic server of the graphql-transport-ws protocol. The token of the connection_init payload decides what it does: {@code secret}
 * authenticates, {@code silent} never acknowledges, {@code expired} closes with 4401, and any other token or none closes with 4403. A
 * subscription streams up to the number of ticks in its {@code count} variable (three by default) and completes, unless its variable
 * {@code hang} is true. It records what each connection sent and how it closed, by connection: a test finds its connection by the variable
 * {@code label} of its subscription.
 */
@ServerWebSocket(value = '/subscriptions', subprotocols = 'graphql-transport-ws')
class SubscriptionServer {

    /**
     * What one connection sent and how it ended.
     */
    static class Connection {
        final List<String> received = new CopyOnWriteArrayList<>()
        final CompletableFuture<Integer> closed = new CompletableFuture<>()
        volatile Map<String, String> headers = [:]
    }

    private static final Map<String, Connection> SESSIONS = new ConcurrentHashMap<>()
    private static final Map<String, Connection> LABELS = new ConcurrentHashMap<>()

    private final ObjectMapper mapper

    SubscriptionServer(ObjectMapper mapper) {
        this.mapper = mapper
    }

    static Connection connection(String label) {
        Connection connection = LABELS.get(label)
        if (connection == null) {
            throw new AssertionError("No connection subscribed with the label " + label)
        }
        connection
    }

    @OnOpen
    void onOpen(WebSocketSession session, HttpRequest<?> request) {
        Map<String, String> headers = [:]
        request.headers.forEach { name, values -> headers[name.toLowerCase(Locale.ROOT)] = values.join(',') }
        SESSIONS.computeIfAbsent(session.id) { new Connection() }.headers = headers
    }

    @OnMessage
    void onMessage(String message, WebSocketSession session) {
        Connection connection = SESSIONS.computeIfAbsent(session.id) { new Connection() }
        connection.received.add(message)
        Map<String, Object> root = mapper.readValue(message, Map)
        Map<String, Object> payload = (Map<String, Object>) root.get('payload')
        switch (root.get('type')) {
            case 'connection_init':
                String token = payload == null ? '' : String.valueOf(payload.get('token'))
                switch (token) {
                    case 'secret':
                        session.sendSync('{"type":"connection_ack"}')
                        break
                    case 'silent':
                        break
                    case 'expired':
                        session.close(new CloseReason(4401, 'Unauthorized'))
                        break
                    default:
                        session.close(new CloseReason(4403, 'Forbidden'))
                }
                break
            case 'subscribe':
                Map<String, Object> variables = (Map<String, Object>) payload.get('variables')
                if (variables != null && variables.get('label') != null) {
                    LABELS.put(String.valueOf(variables.get('label')), connection)
                }
                Object requestedCount = variables == null ? null : variables.get('count')
                int count = requestedCount instanceof Number ? ((Number) requestedCount).intValue() : 3
                for (int i = 1; i <= count; i++) {
                    session.sendSync('{"id":"' + root.get('id') + '","type":"next","payload":{"data":{"ticks":' + i + '}}}')
                }
                if (variables == null || variables.get('hang') != Boolean.TRUE) {
                    session.sendSync('{"id":"' + root.get('id') + '","type":"complete"}')
                }
                break
        }
    }

    @OnClose
    void onClose(CloseReason reason, WebSocketSession session) {
        SESSIONS.get(session.id)?.closed?.complete(reason.code)
    }

    /**
     * A server that speaks the legacy subprotocol.
     */
    @ServerWebSocket(value = '/legacy-subscriptions', subprotocols = 'graphql-ws')
    static class Legacy {

        @OnMessage
        void onMessage(String message) {
        }
    }

    /**
     * A server of the graphql-transport-ws protocol that accepts every connection and streams the number of ticks in the {@code count}
     * variable of a subscription (three by default) before it completes.
     */
    @ServerWebSocket(value = '/open-subscriptions', subprotocols = 'graphql-transport-ws')
    static class Open {

        private final ObjectMapper mapper

        Open(ObjectMapper mapper) {
            this.mapper = mapper
        }

        @OnMessage
        void onMessage(String message, WebSocketSession session) {
            Map<String, Object> root = mapper.readValue(message, Map)
            switch (root.get('type')) {
                case 'connection_init':
                    session.sendSync('{"type":"connection_ack"}')
                    break
                case 'subscribe':
                    Map<String, Object> payload = (Map<String, Object>) root.get('payload')
                    Map<String, Object> variables = (Map<String, Object>) payload.get('variables')
                    Object requestedCount = variables == null ? null : variables.get('count')
                    int count = requestedCount instanceof Number ? ((Number) requestedCount).intValue() : 3
                    for (int i = 1; i <= count; i++) {
                        session.sendSync('{"id":"' + root.get('id') + '","type":"next","payload":{"data":{"ticks":' + i + '}}}')
                    }
                    session.sendSync('{"id":"' + root.get('id') + '","type":"complete"}')
                    break
            }
        }
    }
}
