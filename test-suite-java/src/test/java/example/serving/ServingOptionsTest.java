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
package example.serving;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micronaut.context.ApplicationContext;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the opt-ins for serving requests.
class ServingOptionsTest {

    private static final String QUERY = "{\"query\":\"{ servingHello }\"}";

    private EmbeddedServer server;

    private static Map<String, Object> settings(String idleTimeout) {
        Map<String, Object> settings = new HashMap<>();
        settings.put("micronaut.graphql.tools.http.require-json-content-type", true);
        settings.put("micronaut.graphql.tools.http.check-idle-timeout", true);
        settings.put("micronaut.graphql.tools.execution.timeout", "30s");
        settings.put("micronaut.server.idle-timeout", idleTimeout);
        settings.put("micronaut.graphql.tools.upload.check-origin", true);
        // the server's own refusal of foreign pages on localhost is not what is tested
        settings.put("micronaut.server.cors.localhost-pass-through", true);
        settings.put("graphql.graphql-ws.enabled", true);
        settings.put("micronaut.graphql.tools.graphql-ws.subscriptions-only", true);
        settings.put("micronaut.graphql.tools.protection.document-cache-max-characters", 100_000);
        settings.put("micronaut.graphql.tools.protection.max-depth", 50);
        settings.put("micronaut.graphql.tools.execution.data-loader-dispatch-fallback", "50ms");
        settings.put("micronaut.graphql.tools.execution.data-loader-dispatch-fallback-after-resolvers", true);
        settings.put("micronaut.metrics.binders.graphql.query-cost.enabled", true);
        return settings;
    }

    @BeforeEach
    void start() {
        server = ApplicationContext.run(EmbeddedServer.class, settings("60s"), ServingFixtures.SERVING_OPTIONS);
    }

    @AfterEach
    void stop() {
        server.getApplicationContext().close();
    }

    private HttpResponse<String> post(String contentType, String body, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(server.getURI().resolve("/graphql"))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            request.headers(headers);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void onlyJsonIsServedAndItsCostIsMeasured() throws Exception {
        assertEquals(415, post("text/plain", QUERY).statusCode());
        HttpResponse<String> answer = post("application/json", QUERY);

        assertTrue(answer.body().contains("\"servingHello\":\"hello\""), answer.body());
        SimpleMeterRegistry meters = server.getApplicationContext().getBean(SimpleMeterRegistry.class);
        assertEquals(1, meters.get("graphql.query.depth").summary().count());
    }

    @Test
    void anUploadOfAForeignPageIsRefused() throws Exception {
        String body = "--b\r\nContent-Disposition: form-data; name=\"operations\"\r\n\r\n" + QUERY
                + "\r\n--b\r\nContent-Disposition: form-data; name=\"map\"\r\n\r\n{}\r\n--b--\r\n";

        assertEquals(403, post("multipart/form-data; boundary=b", body, "Origin", "https://other.example").statusCode());
        assertEquals(200, post("multipart/form-data; boundary=b", body, "Origin", "http://" + server.getURI().getAuthority()).statusCode());
    }

    @Test
    void aQueryOverAWebSocketIsRefused() throws Exception {
        LinkedBlockingQueue<String> received = new LinkedBlockingQueue<>();
        URI uri = URI.create("ws://" + server.getHost() + ":" + server.getPort() + "/graphql-ws");
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .subprotocols("graphql-transport-ws")
                .buildAsync(uri, new WebSocket.Listener() {
                    private final StringBuilder message = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        message.append(data);
                        if (last) {
                            received.add(message.toString());
                            message.setLength(0);
                        }
                        webSocket.request(1);
                        return null;
                    }
                })
                .get(10, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"connection_init\"}", true).get(10, TimeUnit.SECONDS);
            String acknowledged = received.poll(10, TimeUnit.SECONDS);
            assertTrue(String.valueOf(acknowledged).contains("connection_ack"), acknowledged);
            socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":" + QUERY + "}", true).get(10, TimeUnit.SECONDS);
            String answer = received.poll(10, TimeUnit.SECONDS);
            assertTrue(String.valueOf(answer).contains("Only subscriptions are served over WebSocket."), answer);
        } finally {
            socket.abort();
        }
    }

    @Test
    void anIdleTimeoutThatIsNotAboveTheExecutionTimeoutFailsTheStart() {
        assertThrows(RuntimeException.class,
                () -> ApplicationContext.run(EmbeddedServer.class, settings("30s"), ServingFixtures.SERVING_OPTIONS).close());
    }
}
