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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.http.HttpHeaders;
import io.micronaut.serde.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientWideSettingsTest {

    @Test
    void aBuilderClientSendsItsSettingsOnEveryCallAndObservesEachOne() throws Exception {
        List<String> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/graphql", exchange -> answer(exchange, received));
        server.start();
        try (ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client")) {
            URI endpoint = URI.create("http://localhost:" + server.getAddress().getPort() + "/graphql");

            // tag::client-wide-settings[]
            List<String> events = new CopyOnWriteArrayList<>();
            List<Long> durations = new CopyOnWriteArrayList<>();
            GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                    .endpoint(endpoint)
                    .objectMapper(mapper)
                    .header("X-Tenant", "books")
                    .requestCustomizer(http -> http.getHeaders().set("Authorization", "Bearer client-token"))
                    .observer(new GraphQLClientObserver() {
                        @Override
                        public Object start(String operationName, OperationType operationType) {
                            // the token carries the start time to end
                            return System.nanoTime();
                        }

                        @Override
                        public void responseReceived(Object token, int status, HttpHeaders headers) {
                            events.add(status + " retry-after=" + headers.get("Retry-After"));
                        }

                        @Override
                        public void end(Object token, String operationName, OperationType operationType,
                                        GraphQLClientOutcome outcome) {
                            durations.add(System.nanoTime() - (Long) token);
                            events.add(operationName + " " + outcome);
                        }
                    })
                    .build();
            // end::client-wide-settings[]

            try {
                client.executeBlocking(GraphQLRequest.builder().document("query Lookup { a }").operationName("Lookup").build());
                GraphQLSession session = client.newSession(Map.of("X-Tenant", "session"));
                session.executeBlocking(GraphQLRequest.builder().document("query Busy { a }").operationName("Busy").build(),
                        http -> http.getHeaders().set("Authorization", "Bearer call-token"));

                assertEquals(List.of("books bearer=client-token", "session bearer=call-token"), received);
                assertEquals(List.of("200 retry-after=null", "Lookup SUCCESS", "503 retry-after=7", "Busy ERROR"), events);
                assertEquals(2, durations.size());
                assertTrue(durations.stream().allMatch(nanos -> nanos >= 0));
            } finally {
                client.close();
            }
        } finally {
            server.stop(0);
        }
    }

    private static void answer(HttpExchange exchange, List<String> received) throws IOException {
        try {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(exchange.getRequestHeaders().getFirst("X-Tenant") + " bearer="
                    + exchange.getRequestHeaders().getFirst("Authorization").substring("Bearer ".length()));
            boolean busy = body.contains("query Busy");
            byte[] bytes = (busy ? "{\"errors\":[{\"message\":\"busy\"}]}" : "{\"data\":{\"a\":1}}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            if (busy) {
                exchange.getResponseHeaders().set("Retry-After", "7");
            }
            exchange.sendResponseHeaders(busy ? 503 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally {
            exchange.close();
        }
    }
}
