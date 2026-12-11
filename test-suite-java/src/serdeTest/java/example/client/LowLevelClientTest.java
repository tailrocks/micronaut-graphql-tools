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
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.Upload;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MicronautTest
class LowLevelClientTest {

    @Serdeable
    record Profile(String username, String fullName) {
    }

    @Serdeable
    record Search(List<Profile> searchProfile) {
    }

    @Inject
    @GraphQLClient("/")
    GraphQLHttpClient client;

    @Inject
    @Client("/")
    HttpClient transport;

    @Test
    void aTypedQueryDecodesTheData() {
        // tag::typed-query[]
        GraphQLRequest<Search> request = GraphQLRequest.builder(Search.class)
                .document("query Find($contains: String!) { searchProfile(contains: $contains) { username fullName } }")
                .operationName("Find")
                .variable("contains", "bob")
                .build();

        GraphQLResponse<Search> response = client.executeBlocking(request);

        assertEquals(List.of(new Profile("bob", "Bob Di")), response.dataOrThrow().searchProfile());
        // end::typed-query[]
        assertEquals(200, response.httpResponse().code());
    }

    @Test
    void aDynamicQueryDecodesAMap() {
        // tag::dynamic-query[]
        GraphQLResponse<Map<String, Object>> response = client.executeBlocking(
                GraphQLRequest.builder().document("{ searchProfile(contains: \"bob\") { username } }").build());

        assertEquals(Map.of("searchProfile", List.of(Map.of("username", "bob"))), response.dataOrThrow());
        // end::dynamic-query[]
    }

    @Test
    void anUploadIsSentWithTheRequest() throws IOException {
        try (LoopbackServer server = new LoopbackServer();
             ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client");
             GraphQLHttpClient.Managed uploadClient = GraphQLHttpClient.builder()
                     .endpoint(server.endpoint())
                     .objectMapper(mapper)
                     .httpClient(transport)
                     .build()) {
            // tag::upload-file[]
            Upload cover = Upload.ofBytes("dune.png", "image/png", new byte[] {1, 2, 3});
            GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder()
                    .document("mutation($input: BookInput!) { addBook(input: $input) { id } }")
                    .operationType(OperationType.MUTATION)
                    .variable("input", Map.of("title", "Dune", "cover", cover))
                    .build();

            GraphQLResponse<Map<String, Object>> response = uploadClient.executeBlocking(request);
            // end::upload-file[]
            assertEquals(Map.of("addBook", Map.of("id", "1")), response.dataOrThrow());
        }
    }

    @Test
    void anUploadIsSentAsAMultipartPartAtItsPath() throws IOException {
        Path file = Files.createTempFile("upload-example", ".csv");
        try (LoopbackServer server = new LoopbackServer();
             ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client");
             GraphQLHttpClient.Managed uploadClient = GraphQLHttpClient.builder()
                     .endpoint(server.endpoint())
                     .objectMapper(mapper)
                     .httpClient(transport)
                     .build()) {
            Files.writeString(file, "a,b\n1,2\n");
            GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder()
                    .document("mutation($input: BookInput!) { addBook(input: $input) { id } }")
                    .operationType(OperationType.MUTATION)
                    .variable("input", Map.of("title", "Dune",
                            "cover", Upload.ofBytes("dune.png", "image/png", new byte[] {1, 2, 3}),
                            "sample", Upload.ofPath(file)))
                    .build();

            uploadClient.executeBlocking(request);

            assertTrue(server.contentType.startsWith("multipart/form-data"));
            assertTrue(server.body.contains("variables.input.cover"));
            assertTrue(server.body.contains("variables.input.sample"));
            assertTrue(server.body.contains("filename=\"dune.png\""));
            assertTrue(server.body.contains("a,b\n1,2\n"));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** Answers every request with one book, so the example needs no server of its own. */
    private static final class LoopbackServer implements AutoCloseable {

        private final HttpServer server;
        private volatile String contentType = "";
        private volatile String body = "";

        private LoopbackServer() throws IOException {
            this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            this.server.createContext("/graphql", this::answer);
            this.server.start();
        }

        private URI endpoint() {
            return URI.create("http://localhost:" + server.getAddress().getPort() + "/graphql");
        }

        private void answer(HttpExchange exchange) throws IOException {
            try {
                contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
                byte[] bytes = "{\"data\":{\"addBook\":{\"id\":\"1\"}}}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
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
