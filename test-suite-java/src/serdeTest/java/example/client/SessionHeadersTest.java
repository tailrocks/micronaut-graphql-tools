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
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SessionHeadersTest implements TestPropertyProvider {

    private HttpServer server;
    private volatile Map<String, String> received = Map.of();

    @Inject
    @GraphQLClient("session-headers")
    GraphQLHttpClient client;

    @Override
    public Map<String, String> getProperties() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", exchange -> {
            Map<String, String> headers = new HashMap<>();
            exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT), values.get(0)));
            received = headers;
            byte[] bytes = "{\"data\":{\"a\":1}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return Map.of("micronaut.server.port", "-1", "micronaut.http.services.session-headers.url",
                "http://localhost:" + server.getAddress().getPort());
    }

    @AfterAll
    void stop() {
        server.stop(0);
    }

    private Map<String, String> sentBy(GraphQLSession session) {
        session.executeBlocking(GraphQLRequest.builder().document("{ a }").build());
        return received;
    }

    @Test
    void aLiveSessionChangesItsHeadersAndTheNextCallSendsThem() {
        // tag::session-headers[]
        GraphQLSession session = client.newSession(Map.of("X-Tenant", "books"));

        session.setHeader("Authorization", "Bearer login-token"); // for example the token that a login returned
        session.setHeader("X-Tenant", "films");                   // replaces the header of the same name
        Map<String, String> sent = sentBy(session);               // a call that sends both headers

        session.setHeader("Authorization", null);                 // null removes a header
        Map<String, String> headers = session.getHeaders();       // a snapshot of what the next call sends: {X-Tenant=films}
        // end::session-headers[]

        assertEquals("Bearer login-token", sent.get("authorization"));
        assertEquals("films", sent.get("x-tenant"));
        assertEquals(Map.of("X-Tenant", "films"), headers);
        assertNull(sentBy(session).get("authorization"));
        assertEquals("books", sentBy(client.newSession(Map.of("X-Tenant", "books"))).get("x-tenant"));
    }

    @Test
    void theCookieHeaderIsTheOneThatTheNextCallSends() {
        GraphQLSession session = client.newSession();
        assertNull(session.cookieHeader());

        // tag::cookie-header[]
        session.addCookie(GraphQLSession.Cookie.of("sid", "abc"));
        session.addCookie(GraphQLSession.Cookie.of("scoped", "1", "/graphql"));
        session.addCookie(GraphQLSession.Cookie.of("elsewhere", "2", "/other"));

        String cookie = session.cookieHeader(); // the cookies that match the endpoint, longest path first: scoped=1; sid=abc
        // end::cookie-header[]

        assertEquals("scoped=1; sid=abc", cookie);
        assertEquals(cookie, sentBy(session).get("cookie"));
    }

    @Test
    void aHeaderThatARequestCannotCarryIsRefusedAndChangesNothing() {
        GraphQLSession session = client.newSession(Map.of("X-Tenant", "books"));

        assertThrows(IllegalArgumentException.class, () -> session.setHeader("X Tenant", "films"));
        assertThrows(IllegalArgumentException.class, () -> session.setHeader("Content-Type", "text/plain"));
        assertThrows(IllegalArgumentException.class, () -> session.setHeader("Cookie", "sid=abc"));
        assertThrows(IllegalArgumentException.class, () -> session.setHeader("X-Tenant", "films\r\nX-Injected: 1"));

        assertEquals(Map.of("X-Tenant", "books"), session.getHeaders());
    }
}
