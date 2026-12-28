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

import com.sun.net.httpserver.HttpServer;
import io.micronaut.graphql.tools.client.GraphQLError;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StatusMatrixTest implements TestPropertyProvider {

    // On Micronaut core 4.10.16 the JDK HTTP client lets the JDK follow redirects: a 302 without a Location header fails inside the JDK
    // before the library sees a status. The floor runs (graphql.test.core-floor) leave 302 out and aRedirectWithoutALocationHasNoStatusOnTheCoreFloor states that case.
    private static final boolean JDK_ON_CORE_FLOOR = "jdk".equals(System.getProperty("graphql.test.http-client"))
            && Boolean.getBoolean("graphql.test.core-floor");
    private static final List<Integer> STATUSES = Stream.of(200, 299, 300, 302, 400, 401, 403, 404, 405, 429, 500, 502, 503)
            .filter(s -> !(JDK_ON_CORE_FLOOR && s == 302))
            .toList();
    private static final String GRAPHQL = "{\"data\":{\"a\":1}}";
    private static final List<String> NOT_GRAPHQL = List.of("{\"message\":\"Not GraphQL\"}", "<html>oops</html>", "Bad Gateway", "");

    private HttpServer server;
    private volatile int status;
    private volatile String body;

    @Inject
    @GraphQLClient("matrix")
    GraphQLHttpClient client;

    @Override
    public Map<String, String> getProperties() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.getResponseHeaders().add("X-Probe", "status-" + status);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        return Map.of("micronaut.server.port", "-1", "micronaut.http.services.matrix.read-timeout", "30s",
                "micronaut.http.services.matrix.url", "http://localhost:" + server.getAddress().getPort());
    }

    @AfterAll
    void stop() {
        server.stop(0);
    }

    private static boolean isResponse(int status) {
        return status >= 200 && status < 300 || status >= 400 && status < 600 && status != 404;
    }

    private GraphQLResponse<Map<String, Object>> call(int answerStatus, String answerBody) {
        status = answerStatus;
        body = answerBody;
        return client.executeBlocking(GraphQLRequest.builder().document("{ a }").build());
    }

    @Test
    void aGraphQLBodyIsAResponseOrATransportFailureByStatus() {
        for (int s : STATUSES) {
            if (isResponse(s)) {
                GraphQLResponse<Map<String, Object>> response = call(s, GRAPHQL);
                assertEquals(s, response.httpResponse().code(), "status " + s);
                assertEquals("status-" + s, response.httpResponse().getHeaders().get("X-Probe"), "status " + s);
                assertEquals(1, response.data().get("a"), "status " + s);
            } else {
                assertTransportFailure(s, GRAPHQL);
            }
        }
    }

    @Test
    void aFailureWithNullDataIsAResponseOnEveryErrorStatusExceptNotFound() {
        // the body of an operation that timed out or was rejected when the server answers it with a 4xx or 5xx status
        String failure = "{\"errors\":[{\"message\":\"The operation did not finish.\",\"locations\":[],"
                + "\"extensions\":{\"code\":\"EXECUTION_TIMEOUT\",\"classification\":\"DataFetchingException\"}}],\"data\":null}";
        for (int s : List.of(400, 408, 429, 500, 502, 503, 504)) {
            GraphQLResponse<Map<String, Object>> response = call(s, failure);
            assertEquals(s, response.httpResponse().code(), "status " + s);
            assertNull(response.data(), "status " + s);
            assertEquals("EXECUTION_TIMEOUT", response.errors().get(0).extensions().get("code"), "status " + s);
            assertThrows(GraphQLErrorsException.class, response::dataOrThrow, "status " + s);
        }
        assertTransportFailure(404, failure);
    }

    @Test
    void aBodyThatIsNotGraphQLIsATransportFailureOnEveryStatus() {
        for (int s : STATUSES) {
            for (String raw : NOT_GRAPHQL) {
                assertTransportFailure(s, raw);
            }
        }
    }

    @Test
    void aLongBodyIsCutToTheBoundOnEveryStatus() {
        String raw = "x".repeat(100_000);
        for (int s : STATUSES) {
            GraphQLTransportException e = assertTransportFailure(s, raw);
            assertEquals(GraphQLTransportException.MAX_BODY_LENGTH, e.getBody().length(), "status " + s);
        }
    }

    @Test
    void errorEntriesExposeJavaBeanGetters() {
        String json = """
                {"errors":[{"message":"Unavailable","locations":[{"line":2,"column":3}],"path":["a",1],
                "extensions":{"code":"UNAVAILABLE"}},{}]}
                """;
        GraphQLResponse<Map<String, Object>> response = call(200, json);
        GraphQLError error = response.getErrors().get(0);

        assertEquals("Unavailable", error.getMessage());
        assertEquals(List.of(new GraphQLError.Location(2, 3)), error.getLocations());
        assertEquals(2, error.getLocations().get(0).getLine());
        assertEquals(3, error.getLocations().get(0).getColumn());
        assertEquals(List.of("a", 1), error.getPath());
        assertEquals(Map.of("code", "UNAVAILABLE"), error.getExtensions());

        GraphQLError empty = response.getErrors().get(1);
        assertEquals("", empty.getMessage());
        assertEquals(List.of(), empty.getLocations());
        assertEquals(List.of(), empty.getPath());
        assertEquals(Map.of(), empty.getExtensions());

        assertArrayEquals(json.getBytes(StandardCharsets.UTF_8), response.httpResponse().getBody(byte[].class).orElseThrow());
        assertEquals("GraphQLError[message=Unavailable, locations=[Location[line=2, column=3]], path=[a, 1], extensions={code=UNAVAILABLE}]",
                error.toString());
    }

    @Test
    void aRedirectWithoutALocationHasNoStatusOnTheCoreFloor() {
        assumeTrue(JDK_ON_CORE_FLOOR, "only the JDK transport on Micronaut core 4.10.16 follows redirects in the JDK");
        GraphQLTransportException e = assertThrows(GraphQLTransportException.class, () -> call(302, GRAPHQL));
        assertEquals(GraphQLTransportException.NO_STATUS, e.getStatus());
        assertTrue(e.getMessage().contains("Invalid redirection"), e.getMessage());
    }

    private GraphQLTransportException assertTransportFailure(int s, String raw) {
        GraphQLTransportException e = assertThrows(GraphQLTransportException.class, () -> call(s, raw), "status " + s);
        assertEquals(s, e.getStatus());
        assertEquals("status-" + s, e.getHeaders().get("X-Probe"), "status " + s);
        assertEquals(raw.substring(0, Math.min(raw.length(), GraphQLTransportException.MAX_BODY_LENGTH)), e.getBody(), "status " + s);
        return e;
    }
}
