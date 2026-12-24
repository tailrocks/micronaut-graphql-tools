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
package example.websocket;

import io.micronaut.context.annotation.Property;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** With Micronaut Serialization, a WebSocket message carries a result as the HTTP answer does, empty values included. */
@MicronautTest
@Property(name = "graphql.graphql-ws.enabled", value = "true")
@Property(name = "graphql.graphql-apollo-ws.enabled", value = "true")
@Property(name = "graphql.graphql-apollo-ws.path", value = "/apollo-ws")
@Property(name = "graphql.graphql-apollo-ws.keep-alive-enabled", value = "false")
@Property(name = "micronaut.serde.serialization.inclusion", value = "NON_EMPTY")
class SerdeWebSocketEmptyValuesTest {

    private static final Argument<Map<String, Object>> OBJECT = Argument.mapOf(String.class, Object.class);

    @Inject
    EmbeddedServer server;

    @Inject
    JsonMapper json;

    @Test
    void bothProtocolsAnswerAsHttpDoes() throws Exception {
        for (String query : new String[] {
                "{ searchProfile(contains: \"Z\") { username } }",
                "{ searchProfile(contains: \"t\") { username @skip(if: true) } }",
                "{ currentUser { username } }",
                "{ currentUser @skip(if: true) { username } }"}) {
            Map<String, Object> answer = post(query);

            assertEquals(answer, payload("graphql-transport-ws", "/graphql-ws", "subscribe", query), query);
            assertEquals(answer, payload("graphql-ws", "/apollo-ws", "start", query), query);
        }
    }

    private Map<String, Object> post(String query) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + server.getHost() + ":" + server.getPort() + "/graphql"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("query", query))))
                .build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return json.readValue(client.send(request, HttpResponse.BodyHandlers.ofString()).body(), OBJECT);
        }
    }

    private Object payload(String protocol, String path, String start, String query) throws Exception {
        BlockingQueue<String> received = new LinkedBlockingQueue<>();
        try (HttpClient client = HttpClient.newHttpClient()) {
            WebSocket socket = client.newWebSocketBuilder().subprotocols(protocol)
                    .buildAsync(URI.create("ws://" + server.getHost() + ":" + server.getPort() + path), new Listener(received))
                    .get(10, TimeUnit.SECONDS);
            socket.sendText(json.writeValueAsString(Map.of("type", "connection_init", "payload", Map.of("client", "test"))), true)
                    .get(10, TimeUnit.SECONDS);
            assertEquals("connection_ack", next(received).get("type"));
            socket.sendText(json.writeValueAsString(Map.of("id", "1", "type", start, "payload", Map.of("query", query))), true)
                    .get(10, TimeUnit.SECONDS);
            Object payload = next(received).get("payload");
            assertEquals("complete", next(received).get("type"));
            socket.abort();
            return payload;
        }
    }

    private Map<String, Object> next(BlockingQueue<String> received) throws IOException, InterruptedException {
        String text = received.poll(10, TimeUnit.SECONDS);
        assertNotNull(text, "no message");
        return json.readValue(text, OBJECT);
    }

    private static final class Listener implements WebSocket.Listener {

        private final BlockingQueue<String> received;
        private final StringBuilder partial = new StringBuilder();

        private Listener(BlockingQueue<String> received) {
            this.received = received;
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                received.add(partial.toString());
                partial.setLength(0);
            }
            socket.request(1);
            return null;
        }
    }
}
