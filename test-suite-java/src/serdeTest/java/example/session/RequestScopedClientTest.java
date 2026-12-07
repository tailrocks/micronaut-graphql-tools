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
package example.session;

import com.sun.net.httpserver.HttpServer;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.serde.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A header and a cookie that one call sets reach the explicit endpoint on that call only, and never change the session or another session.
 */
class RequestScopedClientTest {

    @Test
    void aRequestScopedHeaderAndCookieApplyToOneCallOfAnExplicitEndpointOnly() throws Exception {
        List<List<String>> seen = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/explicit/graphql", exchange -> {
            exchange.getRequestBody().readAllBytes();
            seen.add(Arrays.asList(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("X-Session"),
                    exchange.getRequestHeaders().getFirst("X-Request"), exchange.getRequestHeaders().getFirst("Cookie")));
            byte[] body = "{\"data\":{\"ok\":true}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try (ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client");
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(URI.create("http://localhost:" + server.getAddress().getPort() + "/explicit/graphql"))
                     .objectMapper(mapper)
                     .build()) {
            GraphQLSession alpha = client.newSession(Map.of("X-Session", "alpha"), List.of(GraphQLSession.Cookie.of("sid", "alpha")));
            GraphQLSession beta = client.newSession(Map.of("X-Session", "beta"), List.of(GraphQLSession.Cookie.of("sid", "beta")));
            GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder().document("{ ok }").build();

            alpha.executeBlocking(request, http -> {
                http.getHeaders().set("X-Request", "once");
                http.getHeaders().set("X-Session", "override");
                http.getHeaders().set("Cookie", "sid=override");
            });
            alpha.executeBlocking(request);
            beta.executeBlocking(request);

            assertEquals(Arrays.asList("/explicit/graphql", "override", "once", "sid=override"), seen.get(0));
            assertEquals(Arrays.asList("/explicit/graphql", "alpha", null, "sid=alpha"), seen.get(1));
            assertEquals(Arrays.asList("/explicit/graphql", "beta", null, "sid=beta"), seen.get(2));
            assertEquals("alpha", alpha.getCookies().get(0).value());
        } finally {
            server.stop(0);
        }
    }
}
