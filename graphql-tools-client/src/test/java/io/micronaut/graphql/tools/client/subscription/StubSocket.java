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
package io.micronaut.graphql.tools.client.subscription;

import io.micronaut.http.HttpRequest;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketSession;
import io.micronaut.websocket.annotation.OnClose;
import io.micronaut.websocket.annotation.OnMessage;
import io.micronaut.websocket.annotation.OnOpen;
import io.micronaut.websocket.annotation.ServerWebSocket;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A synthetic server of the graphql-transport-ws protocol. The {@code mode} of the connection_init payload and the {@code end} of the
 * subscribe variables decide how it behaves. It records what each connection sent and how it closed, by connection: a test finds its
 * connection by the {@code label} that it puts in the connection_init payload, so tests share no state.
 *
 * <p>A connection that never sent a message has no entry here and nobody closes it on its behalf: a test that expects the client to close
 * such a session must wait on the connection of a label that was sent, otherwise it would time out instead of failing clearly.
 *
 * <p>The results of a subscription are written back to back, with no pause. A client that closes its socket while a later result is
 * still on its way answers that result with a TCP reset, and the reset can discard the close frame (and the complete message) before
 * this server reads them: the connection then ends with 1006 instead of the code that the client sent. A test that cancels after
 * some results must therefore subscribe for exactly that many ({@code count}), and end with {@code hang}.
 */
@ServerWebSocket(value = "/subscriptions", subprotocols = "graphql-transport-ws")
public class StubSocket {

    /**
     * What one connection sent and how it ended.
     */
    public static final class Connection {
        public final List<String> received = new CopyOnWriteArrayList<>();
        public final CompletableFuture<Integer> closed = new CompletableFuture<>();
        public volatile Map<String, Object> init;
        public volatile String path;
        public volatile String query;
        public volatile Map<String, String> headers = Map.of();
    }

    /** The handshake header that names the connection of a test, for a connection that never sends a message. */
    public static final String HANDSHAKE_LABEL = "x-stub-label";

    private static final Map<String, Connection> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<String, List<Connection>> LABELS = new ConcurrentHashMap<>();

    private final ObjectMapper mapper;

    public StubSocket(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * Returns the connections that sent a connection_init with the label, oldest first.
     *
     * @param label the label of the connection_init payload
     * @return the connections
     */
    public static List<Connection> connections(String label) {
        return LABELS.getOrDefault(label, List.of());
    }

    /**
     * Returns the one connection that sent a connection_init with the label.
     *
     * @param label the label of the connection_init payload
     * @return the connection
     */
    public static Connection connection(String label) {
        List<Connection> found = connections(label);
        if (found.size() != 1) {
            throw new AssertionError("Expected one connection with the label " + label + " but found " + found.size());
        }
        return found.get(0);
    }

    @OnOpen
    public void onOpen(WebSocketSession session, HttpRequest<?> request) {
        Connection connection = SESSIONS.computeIfAbsent(session.getId(), id -> new Connection());
        Map<String, String> headers = new java.util.TreeMap<>();
        request.getHeaders().forEach((name, values) -> headers.put(name.toLowerCase(java.util.Locale.ROOT), String.join(",", values)));
        connection.headers = headers;
        connection.query = request.getUri().getRawQuery();
        String label = headers.get(HANDSHAKE_LABEL);
        if (label != null) {
            // a handshake that names its connection registers it before any message, so a test can find a connection that sent nothing
            LABELS.computeIfAbsent(label, key -> new CopyOnWriteArrayList<>()).add(connection);
        }
    }

    @OnMessage
    @SuppressWarnings("unchecked")
    public void onMessage(String message, WebSocketSession session) throws IOException {
        Connection connection = SESSIONS.computeIfAbsent(session.getId(), id -> new Connection());
        connection.received.add(message);
        connection.path = session.getRequestURI().getPath();
        Map<String, Object> root = mapper.readValue(message, Map.class);
        String type = (String) root.get("type");
        Map<String, Object> payload = (Map<String, Object>) root.get("payload");
        switch (type) {
            case "connection_init" -> {
                connection.init = payload;
                if (payload != null && payload.get("label") != null) {
                    LABELS.computeIfAbsent(String.valueOf(payload.get("label")), label -> new CopyOnWriteArrayList<>()).add(connection);
                }
                String mode = payload == null ? "" : String.valueOf(payload.get("mode"));
                if (mode.equals("silent")) {
                    return;
                }
                if (mode.equals("reject")) {
                    session.close(new CloseReason(4403, "Forbidden"));
                } else if (mode.startsWith("close:")) {
                    session.close(new CloseReason(Integer.parseInt(mode.substring(6)), "closed"));
                } else if (mode.equals("unknown")) {
                    session.sendSync("{\"type\":\"surprise\"}");
                } else if (mode.equals("ping-first")) {
                    session.sendSync("{\"type\":\"ping\"}");
                    session.sendSync("{\"type\":\"connection_ack\"}");
                } else {
                    session.sendSync("{\"type\":\"connection_ack\"}");
                    if (mode.equals("ping")) {
                        session.sendSync("{\"type\":\"ping\"}");
                    }
                }
            }
            case "subscribe" -> {
                String id = (String) root.get("id");
                Map<String, Object> variables = (Map<String, Object>) payload.get("variables");
                int count = variables == null || variables.get("count") == null ? 3 : ((Number) variables.get("count")).intValue();
                String end = variables == null || variables.get("end") == null ? "complete" : (String) variables.get("end");
                if (end.equals("foreign")) {
                    // frames of another subscription, sent before the own results: the client must ignore all three
                    session.sendSync("{\"id\":\"2\",\"type\":\"complete\"}");
                    session.sendSync("{\"id\":\"2\",\"type\":\"error\",\"payload\":[{\"message\":\"foreign\"}]}");
                    session.sendSync("{\"id\":\"2\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":99}}}");
                }
                if (variables != null && variables.get("label") != null) {
                    // a subscription without a connection payload names its connection in the variables instead
                    LABELS.computeIfAbsent(String.valueOf(variables.get("label")), label -> new CopyOnWriteArrayList<>()).add(connection);
                }
                for (int i = 1; i <= count; i++) {
                    session.sendSync("{\"id\":\"" + id + "\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":" + i + "}}}");
                }
                switch (end) {
                    case "complete", "foreign" -> session.sendSync("{\"id\":\"" + id + "\",\"type\":\"complete\"}");
                    case "error" -> session.sendSync("{\"id\":\"" + id + "\",\"type\":\"error\",\"payload\":[{\"message\":\"boom\"}]}");
                    case "next-errors" -> session.sendSync("{\"id\":\"" + id + "\",\"type\":\"next\",\"payload\":{\"errors\":[{\"message\":\"bad\"}],\"data\":null}}");
                    case "next-no-payload" -> session.sendSync("{\"id\":\"" + id + "\",\"type\":\"next\"}");
                    case "close" -> session.close(new CloseReason(1000, "done"));
                    case "amount-number", "amount-string" -> {
                        String amount = end.equals("amount-string") ? "\"10.00\"" : "10.00";
                        session.sendSync("{\"id\":\"" + id + "\",\"type\":\"next\",\"payload\":{\"data\":{\"amount\":" + amount + "}}}");
                        session.sendSync("{\"id\":\"" + id + "\",\"type\":\"complete\"}");
                    }
                    case "sized" -> session.sendSync(sizedMessage(id, ((Number) variables.get("bytes")).intValue()));
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    /** A next message of exactly that many bytes, the last bytes of which are in its extensions. */
    private static String sizedMessage(String id, int bytes) {
        String start = "{\"id\":\"" + id + "\",\"type\":\"next\",\"payload\":{\"data\":{\"ticks\":1},\"extensions\":{\"pad\":\"";
        String end = "\"}}}";
        return start + "x".repeat(bytes - start.length() - end.length()) + end;
    }

    @OnClose
    public void onClose(CloseReason reason, WebSocketSession session) {
        Connection connection = SESSIONS.get(session.getId());
        if (connection != null) {
            connection.closed.complete(reason.getCode());
        }
    }
}
