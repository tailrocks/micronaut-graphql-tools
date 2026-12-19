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
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.http.client.HttpClient;
import io.micronaut.serde.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProgrammaticClientTest {

    @Test
    void programmaticClientsUseIndependentEndpointsAndSessionState() throws Exception {
        try (LoopbackServer firstServer = new LoopbackServer("first", "/api/v1/graphql");
             LoopbackServer secondServer = new LoopbackServer("second", "/other/graphql");
             ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client");
             HttpClient borrowedTransport = HttpClient.create(firstServer.endpoint().resolve("/").toURL())) {
            URI firstEndpoint = firstServer.endpoint();
            URI secondEndpoint = secondServer.endpoint();
            assertNotEquals(firstEndpoint, secondEndpoint);
            assertFalse(firstEndpoint.getPath().equals("/"));
            assertFalse(secondEndpoint.getPath().equals("/"));

            // tag::programmatic-client[]
            GraphQLHttpClient.Managed firstClient = GraphQLHttpClient.builder()
                    .endpoint(firstEndpoint)
                    .objectMapper(mapper)
                    .httpClient(borrowedTransport)
                    .sessionHeaders(Map.of("X-Client", "programmatic", "X-Mode", "default"))
                    .sessionClock(Clock.fixed(Instant.parse("2010-01-01T00:00:00Z"), ZoneOffset.UTC))
                    .build();
            GraphQLHttpClient.Managed secondClient = GraphQLHttpClient.builder()
                    .endpoint(secondEndpoint)
                    .objectMapper(mapper)
                    .sessionClock(Clock.fixed(Instant.parse("2010-01-01T00:00:00Z"), ZoneOffset.UTC))
                    .build();
            GraphQLSession firstSession = firstClient.newSession(Map.of("x-mode", "first", "X-Session", "alpha"));
            GraphQLSession secondSession = firstClient.newSession(Map.of("X-Session", "beta"));
            GraphQLSession otherEndpointSession = secondClient.newSession(Map.of("X-Session", "other"));
            // end::programmatic-client[]

            try {
                assertEquals("first", firstSession.executeBlocking(dynamicQuery("query Read { endpoint }"))
                        .dataOrThrow().get("endpoint"));
                assertEquals("first", secondSession.executeBlocking(operation("Read", OperationType.QUERY, "query Read { endpoint }"))
                        .dataOrThrow().get("endpoint"));
                assertEquals("first", secondSession.executeBlocking(operation("ReadAgain", OperationType.QUERY, "query ReadAgain { endpoint }"))
                        .dataOrThrow().get("endpoint"));

                assertEquals(Map.of("changed", true), firstSession.executeBlocking(
                        operation("Change", OperationType.MUTATION, "mutation Change { changed }"))
                        .dataOrThrow());
                var partial = firstSession.executeBlocking(operation("Partial", OperationType.QUERY, "query Partial { available }"));
                assertEquals(502, partial.httpResponse().code());
                assertEquals("partial", partial.data().get("available"));
                assertEquals("field unavailable", partial.errors().get(0).message());

                assertEquals("second", otherEndpointSession.executeBlocking(
                        operation("Read", OperationType.QUERY, "query Read { endpoint }"))
                        .dataOrThrow().get("endpoint"));
                assertEquals("second", otherEndpointSession.executeBlocking(
                        operation("ReadAgain", OperationType.QUERY, "query ReadAgain { endpoint }"))
                        .dataOrThrow().get("endpoint"));
                assertEquals("/api/v1/graphql", firstServer.requests().get(0).path());
                assertEquals("/other/graphql", secondServer.requests().get(0).path());
                assertEquals(2, secondServer.requests().size());
                assertNull(secondServer.requests().get(0).cookie());
                assertEquals("session=other", secondServer.requests().get(1).cookie());

                List<ObservedRequest> firstRequests = firstServer.requests();
                assertEquals("programmatic", firstRequests.get(0).client());
                assertEquals("first", firstRequests.get(0).mode());
                assertEquals("alpha", firstRequests.get(0).session());
                assertEquals("default", firstRequests.get(1).mode());
                assertEquals("beta", firstRequests.get(1).session());
                assertNull(firstRequests.get(1).cookie());
                assertEquals("session=beta", firstRequests.get(2).cookie());
                assertEquals("session=alpha", firstRequests.get(3).cookie());
                assertEquals("session=alpha", firstRequests.get(4).cookie());
                assertEquals("alpha", firstSession.getCookies().get(0).value());
                assertEquals("beta", secondSession.getCookies().get(0).value());
                assertEquals(Instant.parse("2010-01-02T00:00:00Z"), firstSession.getCookies().get(0).expires());
                assertEquals(Instant.parse("2010-01-02T00:00:00Z"), secondSession.getCookies().get(0).expires());
                assertEquals("other", otherEndpointSession.getCookies().get(0).value());

                firstClient.close();
                assertEquals(200, borrowedTransport.toBlocking()
                        .exchange(HttpRequest.GET(firstEndpoint), String.class).getStatus().getCode());
            } finally {
                // tag::programmatic-close[]
                firstClient.close();
                secondClient.close();
                // end::programmatic-close[]
            }
        }
    }

    @Test
    void builderFailuresNameTheSettingWithExactMessages() throws Exception {
        try (ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client")) {
            IllegalStateException missingEndpoint = assertThrows(IllegalStateException.class,
                    () -> GraphQLHttpClient.builder().build());
            assertEquals("The endpoint setting is required to build a GraphQLHttpClient", missingEndpoint.getMessage());

            IllegalStateException missingMapper = assertThrows(IllegalStateException.class,
                    () -> GraphQLHttpClient.builder().endpoint(URI.create("http://localhost/graphql")).build());
            assertEquals("The objectMapper setting is required to build a GraphQLHttpClient", missingMapper.getMessage());

            IllegalArgumentException relativeEndpoint = assertThrows(IllegalArgumentException.class,
                    () -> GraphQLHttpClient.builder().endpoint(URI.create("/graphql")).objectMapper(mapper).build());
            assertEquals("The endpoint setting must be an absolute HTTP(S) URI with a host and no query or fragment",
                    relativeEndpoint.getMessage());
        }
    }

    @Test
    void clientOwnsTheTransportThatItBuildsFromAConfiguration() throws Exception {
        try (LoopbackServer server = new LoopbackServer("configured", "/graphql");
             ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client")) {
            URI endpoint = server.endpoint();

            // tag::programmatic-configuration[]
            DefaultHttpClientConfiguration configuration = new DefaultHttpClientConfiguration();
            configuration.setReadTimeout(Duration.ofSeconds(5));
            configuration.setExceptionOnErrorStatus(false);
            configuration.setFollowRedirects(false);

            GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                    .endpoint(endpoint)
                    .objectMapper(mapper)
                    .httpClientConfiguration(configuration)
                    .build();
            // end::programmatic-configuration[]

            try {
                assertEquals("configured", client.executeBlocking(dynamicQuery("query Read { endpoint }"))
                        .dataOrThrow().get("endpoint"));
                var partial = client.executeBlocking(operation("Partial", OperationType.QUERY, "query Partial { available }"));
                assertEquals(502, partial.httpResponse().code());
            } finally {
                client.close();
            }
        }
    }

    @Test
    void builderRejectsATransportTogetherWithAConfiguration() throws Exception {
        try (ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client");
             HttpClient transport = HttpClient.create(URI.create("http://localhost/").toURL())) {
            IllegalStateException both = assertThrows(IllegalStateException.class,
                    () -> GraphQLHttpClient.builder().endpoint(URI.create("http://localhost/graphql")).objectMapper(mapper)
                            .httpClient(transport).httpClientConfiguration(new DefaultHttpClientConfiguration()).build());
            assertTrue(both.getMessage().startsWith("Set either httpClient or httpClientConfiguration"));
        }
    }

    private static OperationDescriptor<Map<String, Object>, Map<String, Object>> operation(String name, OperationType kind,
                                                                                            String document) {
        return new OperationDescriptor<>() {
            @Override
            public String getName() {
                return name;
            }

            @Override
            public OperationType getKind() {
                return kind;
            }

            @Override
            public String getDocument() {
                return document;
            }

            @Override
            public String getHash() {
                try {
                    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(document.getBytes(StandardCharsets.UTF_8)));
                } catch (NoSuchAlgorithmException e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            public Map<String, Object> getVariables() {
                return Map.of();
            }

            @Override
            public Argument<Map<String, Object>> getResultType() {
                return Argument.mapOf(String.class, Object.class);
            }

            @Override
            public String getRootField() {
                return null;
            }
        };
    }

    private static GraphQLRequest<Map<String, Object>> dynamicQuery(String document) {
        return GraphQLRequest.builder().document(document).build();
    }

    private record ObservedRequest(String path, String client, String mode, String session, String cookie) {
    }

    private static final class LoopbackServer implements AutoCloseable {

        private final String name;
        private final String path;
        private final HttpServer server;
        private final List<ObservedRequest> requests = new CopyOnWriteArrayList<>();

        private LoopbackServer(String name, String path) throws IOException {
            this.name = name;
            this.path = path;
            this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            this.server.createContext(path, this::handle);
            this.server.start();
        }

        private URI endpoint() {
            return URI.create("http://localhost:" + server.getAddress().getPort() + path);
        }

        private List<ObservedRequest> requests() {
            return List.copyOf(requests);
        }

        private void handle(HttpExchange exchange) throws IOException {
            try {
                String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String session = exchange.getRequestHeaders().getFirst("X-Session");
                requests.add(new ObservedRequest(exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("X-Client"),
                        exchange.getRequestHeaders().getFirst("X-Mode"), session,
                        exchange.getRequestHeaders().getFirst("Cookie")));

                int status = 200;
                String response;
                if (requestBody.contains("query Partial")) {
                    status = 502;
                    response = "{\"data\":{\"available\":\"partial\"},\"errors\":[{\"message\":\"field unavailable\"}]}";
                } else if (requestBody.contains("mutation Change")) {
                    response = "{\"data\":{\"changed\":true}}";
                } else {
                    response = "{\"data\":{\"endpoint\":\"" + name + "\"}}";
                }
                if (session != null) {
                    exchange.getResponseHeaders().add("Set-Cookie",
                            "session=" + session + "; Path=/; Expires=Sat, 02 Jan 2010 00:00:00 GMT");
                }
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } finally {
                exchange.close();
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
