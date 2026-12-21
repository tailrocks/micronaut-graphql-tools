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
package example.persistedqueries;

import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.uri.UriBuilder;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.WebSocket;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): automatic persisted queries over POST and over GET with a hash and no
// query, an allow-list from a file and from a store bean of the application, and the same allow-list on both WebSocket protocols,
// where a hash travels without a query member (#1839).
class PersistedQueriesTest {

    private static final String QUERY = "{ persistedHello }";
    private static final String HASH = "29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41";
    private static final String EXTENSIONS = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"" + HASH + "\"}}";

    private static EmbeddedServer start(String mode, String location, String... environments) {
        return start(new HashMap<>(), mode, location, environments);
    }

    private static EmbeddedServer start(Map<String, Object> properties, String mode, String location, String... environments) {
        properties.put("micronaut.server.port", -1);
        properties.putIfAbsent("graphql.graphql-ws.enabled", true);
        properties.put("micronaut.graphql.tools.persisted-queries.mode", mode);
        if (location != null) {
            properties.put("micronaut.graphql.tools.persisted-queries.location", location);
        }
        return ApplicationContext.run(EmbeddedServer.class, properties, environments);
    }

    private static String post(HttpClient client, String body) {
        return client.toBlocking().retrieve(HttpRequest.POST("/graphql", body).contentType(MediaType.APPLICATION_JSON), String.class);
    }

    @Test
    void aClientRegistersAQueryOnceAndThenSendsItsHashOnly() {
        try (EmbeddedServer server = start("apq", null, PersistedQueryFixtures.ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            String unknown = post(client, "{\"extensions\":" + EXTENSIONS + "}");
            assertTrue(unknown.contains("PERSISTED_QUERY_NOT_FOUND"), unknown);
            assertFalse(unknown.contains("\"data\""), unknown);

            String registered = post(client, "{\"query\":\"" + QUERY + "\",\"extensions\":" + EXTENSIONS + "}");
            assertTrue(registered.contains("\"persistedHello\":\"world\""), registered);

            String byHash = post(client, "{\"extensions\":" + EXTENSIONS + "}");
            assertTrue(byHash.contains("\"persistedHello\":\"world\""), byHash);

            String mismatch = post(client, "{\"query\":\"{ persistedHello __typename }\",\"extensions\":" + EXTENSIONS + "}");
            assertTrue(mismatch.contains("PERSISTED_QUERY_HASH_MISMATCH"), mismatch);
        }
    }

    @Test
    void aGetWithTheHashAndNoQueryReadsTheStore() {
        try (EmbeddedServer server = start("apq", null, PersistedQueryFixtures.ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            String uri = UriBuilder.of("/graphql").queryParam("extensions", EXTENSIONS).build().toString();
            String unknown = client.toBlocking().retrieve(HttpRequest.GET(uri), String.class);
            assertTrue(unknown.contains("PERSISTED_QUERY_NOT_FOUND"), unknown);

            post(client, "{\"query\":\"" + QUERY + "\",\"extensions\":" + EXTENSIONS + "}");
            String served = client.toBlocking().retrieve(HttpRequest.GET(uri), String.class);
            assertTrue(served.contains("\"persistedHello\":\"world\""), served);
        }
    }

    @Test
    void anAllowListFromAFileRunsOnlyItsQueries() {
        try (EmbeddedServer server = start("allow-list", "classpath:persisted/allowed.json", PersistedQueryFixtures.ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            String known = post(client, "{\"extensions\":" + EXTENSIONS + "}");
            assertTrue(known.contains("\"persistedHello\":\"world\""), known);

            String text = post(client, "{\"query\":\"{ persistedHello __typename }\"}");
            assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text);
            assertFalse(text.contains("world"), text);
        }
    }

    @Test
    void anAllowListFromAStoreBeanRunsOnlyItsQueries() {
        try (EmbeddedServer server = start("allow-list", null, PersistedQueryFixtures.ENVIRONMENT, PersistedQueryFixtures.STORE_ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            String known = post(client, "{\"extensions\":" + EXTENSIONS + "}");
            assertTrue(known.contains("\"persistedHello\":\"world\""), known);

            String unknown = post(client, "{\"query\":\"" + QUERY + "\"}");
            assertTrue(unknown.contains("PERSISTED_QUERY_NOT_ALLOWED"), unknown);
        }
    }

    @Test
    void anAllowListJudgesAGraphqlTransportWsOperation() throws Exception {
        try (EmbeddedServer server = start("allow-list", "classpath:persisted/allowed.json", PersistedQueryFixtures.ENVIRONMENT)) {
            String known = operation(server, "graphql-transport-ws", "subscribe", "{\"extensions\":" + EXTENSIONS + "}");
            assertTrue(known.contains("\"persistedHello\":\"world\""), known);

            String text = operation(server, "graphql-transport-ws", "subscribe", "{\"query\":\"" + QUERY + "\"}");
            assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text);
        }
    }

    @Test
    void anAllowListJudgesAnApolloStartOperationThatCarriesTheHashAlone() throws Exception {
        Map<String, Object> properties = new HashMap<>();
        // both protocols serve one path, so the Apollo one runs alone
        properties.put("graphql.graphql-apollo-ws.enabled", true);
        properties.put("graphql.graphql-ws.enabled", false);
        try (EmbeddedServer server = start(properties, "allow-list", "classpath:persisted/allowed.json", PersistedQueryFixtures.ENVIRONMENT)) {
            String hashOnly = operation(server, "graphql-ws", "start", "{\"extensions\":" + EXTENSIONS + "}");
            assertTrue(hashOnly.contains("\"persistedHello\":\"world\""), hashOnly);

            String empty = operation(server, "graphql-ws", "start", "{\"query\":\"\",\"extensions\":" + EXTENSIONS + "}");
            assertTrue(empty.contains("\"persistedHello\":\"world\""), empty);

            String text = operation(server, "graphql-ws", "start", "{\"query\":\"" + QUERY + "\"}");
            assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text);
        }
    }

    private static final Pattern RESULT = Pattern.compile("\"type\"\\s*:\\s*\"(next|data|error)\"");

    /** Opens a connection, sends one operation with the given payload, and returns the first result or error message of it. */
    private static String operation(EmbeddedServer server, String subprotocol, String startType, String payload) throws Exception {
        BlockingQueue<String> received = new LinkedBlockingQueue<>();
        WebSocket.Listener listener = new WebSocket.Listener() {
            private final StringBuilder buffer = new StringBuilder();

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                buffer.append(data);
                if (last) {
                    received.add(buffer.toString());
                    buffer.setLength(0);
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                received.add("closed " + statusCode + " " + reason);
                return null;
            }
        };
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();
        WebSocket socket = http.newWebSocketBuilder().subprotocols(subprotocol)
                .buildAsync(URI.create("ws://" + server.getHost() + ":" + server.getPort() + "/graphql-ws"), listener)
                .get(10, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"connection_init\"}", true).get(10, TimeUnit.SECONDS);
            socket.sendText("{\"id\":\"1\",\"type\":\"" + startType + "\",\"payload\":" + payload + "}", true).get(10, TimeUnit.SECONDS);
            while (true) {
                String text = received.poll(10, TimeUnit.SECONDS);
                assertTrue(text != null, "no result or error message within 10 seconds");
                assertFalse(text.startsWith("closed"), text + " after " + payload);
                if (RESULT.matcher(text).find() && text.contains("\"id\":\"1\"")) {
                    return text;
                }
            }
        } finally {
            try {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(10, TimeUnit.SECONDS);
            } catch (java.util.concurrent.ExecutionException ignored) {
                // the server may have closed the connection already
            } finally {
                http.close();
            }
        }
    }
}
