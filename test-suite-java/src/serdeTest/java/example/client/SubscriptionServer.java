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
package example.client;

import io.micronaut.http.HttpRequest;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketSession;
import io.micronaut.websocket.annotation.OnClose;
import io.micronaut.websocket.annotation.OnMessage;
import io.micronaut.websocket.annotation.OnOpen;
import io.micronaut.websocket.annotation.ServerWebSocket;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A synthetic server of the graphql-transport-ws protocol. The token of the connection_init payload decides what it does: {@code secret}
 * authenticates, {@code silent} never acknowledges, {@code expired} closes with 4401, and any other token or none closes with 4403. A
 * subscription streams up to the number of ticks in its {@code count} variable (three by default) and completes, unless its variable
 * {@code hang} is true. It records what each connection sent and how it closed, by connection: a test finds its connection by the variable
 * {@code label} of its subscription.
 */
@ServerWebSocket(value = "/subscriptions", subprotocols = "graphql-transport-ws")
public class SubscriptionServer {

    /**
     * What one connection sent and how it ended.
     */
    static final class Connection {
        final List<String> received = new CopyOnWriteArrayList<>();
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        volatile Map<String, String> headers = Map.of();
    }

    private static final Map<String, Connection> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<String, Connection> LABELS = new ConcurrentHashMap<>();

    private final ObjectMapper mapper;

    public SubscriptionServer(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    static Connection connection(String label) {
        Connection connection = LABELS.get(label);
        if (connection == null) {
            throw new AssertionError("No connection subscribed with the label " + label);
        }
        return connection;
    }

    @OnOpen
    public void onOpen(WebSocketSession session, HttpRequest<?> request) {
        Map<String, String> headers = new HashMap<>();
        request.getHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT), String.join(",", values)));
        SESSIONS.computeIfAbsent(session.getId(), id -> new Connection()).headers = headers;
    }

    @OnMessage
    @SuppressWarnings("unchecked")
    public void onMessage(String message, WebSocketSession session) throws IOException {
        Connection connection = SESSIONS.computeIfAbsent(session.getId(), id -> new Connection());
        connection.received.add(message);
        Map<String, Object> root = mapper.readValue(message, Map.class);
        Map<String, Object> payload = (Map<String, Object>) root.get("payload");
        switch ((String) root.get("type")) {
            case "connection_init" -> {
                String token = payload == null ? "" : String.valueOf(payload.get("token"));
                switch (token) {
                    case "secret" -> session.sendSync("{\"type\":\"connection_ack\"}");
                    case "silent" -> {
                    }
                    case "expired" -> session.close(new CloseReason(4401, "Unauthorized"));
                    default -> session.close(new CloseReason(4403, "Forbidden"));
                }
            }
            case "subscribe" -> {
                Map<String, Object> variables = (Map<String, Object>) ((Map<String, Object>) payload).get("variables");
                if (variables != null && variables.get("label") != null) {
                    LABELS.put(String.valueOf(variables.get("label")), connection);
                }
                Object requestedCount = variables == null ? null : variables.get("count");
                int count = requestedCount instanceof Number number ? number.intValue() : 3;
                for (int i = 1; i <= count; i++) {
                    session.sendSync("{\"id\":\"" + root.get("id") + "\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":" + i + "}}}");
                }
                if (variables == null || !Boolean.TRUE.equals(variables.get("hang"))) {
                    session.sendSync("{\"id\":\"" + root.get("id") + "\",\"type\":\"complete\"}");
                }
            }
            default -> {
            }
        }
    }

    @OnClose
    public void onClose(CloseReason reason, WebSocketSession session) {
        Connection connection = SESSIONS.get(session.getId());
        if (connection != null) {
            connection.closed.complete(reason.getCode());
        }
    }

    /**
     * A server that speaks the legacy subprotocol.
     */
    @ServerWebSocket(value = "/legacy-subscriptions", subprotocols = "graphql-ws")
    public static class Legacy {

        @OnMessage
        public void onMessage(String message) {
        }
    }

    /**
     * A server of the graphql-transport-ws protocol that accepts every connection and streams the number of ticks in the {@code count}
     * variable of a subscription (three by default) before it completes.
     */
    @ServerWebSocket(value = "/open-subscriptions", subprotocols = "graphql-transport-ws")
    public static class Open {

        private final ObjectMapper mapper;

        public Open(ObjectMapper mapper) {
            this.mapper = mapper;
        }

        @OnMessage
        @SuppressWarnings("unchecked")
        public void onMessage(String message, WebSocketSession session) throws IOException {
            Map<String, Object> root = mapper.readValue(message, Map.class);
            switch ((String) root.get("type")) {
                case "connection_init" -> session.sendSync("{\"type\":\"connection_ack\"}");
                case "subscribe" -> {
                    Map<String, Object> payload = (Map<String, Object>) root.get("payload");
                    Map<String, Object> variables = (Map<String, Object>) payload.get("variables");
                    Object requestedCount = variables == null ? null : variables.get("count");
                    int count = requestedCount instanceof Number number ? number.intValue() : 3;
                    for (int i = 1; i <= count; i++) {
                        session.sendSync("{\"id\":\"" + root.get("id") + "\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":" + i + "}}}");
                    }
                    session.sendSync("{\"id\":\"" + root.get("id") + "\",\"type\":\"complete\"}");
                }
                default -> {
                }
            }
        }
    }
}
