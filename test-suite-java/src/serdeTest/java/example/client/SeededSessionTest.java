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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SeededSessionTest implements TestPropertyProvider {

    private HttpServer server;
    private volatile String received;
    private volatile String setCookie;

    @Inject
    @GraphQLClient("seeded")
    GraphQLHttpClient client;

    @Override
    public Map<String, String> getProperties() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", exchange -> {
            received = exchange.getRequestHeaders().getFirst("Cookie");
            byte[] bytes = "{\"data\":{\"a\":1}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            if (setCookie != null) {
                exchange.getResponseHeaders().add("Set-Cookie", setCookie);
            }
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return Map.of("micronaut.server.port", "-1", "micronaut.http.services.seeded.url", "http://localhost:" + server.getAddress().getPort());
    }

    @AfterAll
    void stop() {
        server.stop(0);
    }

    private String cookieSentBy(GraphQLSession session) {
        session.executeBlocking(GraphQLRequest.builder().document("{ a }").build());
        return received;
    }

    @Test
    void seededCookiesAreSentOnTheFirstCallAndAResponseCookieOverridesOne() {
        setCookie = null;
        // tag::seed[]
        GraphQLSession session = client.newSession(Map.of("X-Tenant", "books"),
                List.of(GraphQLSession.Cookie.of("sid", "seeded"), GraphQLSession.Cookie.of("scoped", "1", "/graphql")));

        assertEquals("scoped=1; sid=seeded", cookieSentBy(session));
        // end::seed[]

        setCookie = "sid=fresh; Path=/";
        cookieSentBy(session);
        setCookie = null;
        assertEquals("scoped=1; sid=fresh", cookieSentBy(session));
    }

    @Test
    void sessionsSeededDifferentlyDoNotSeeEachOthersCookies() {
        setCookie = null;
        GraphQLSession first = client.newSession(List.of(GraphQLSession.Cookie.of("sid", "one")));
        GraphQLSession second = client.newSession(List.of(GraphQLSession.Cookie.of("sid", "two")));

        assertEquals("sid=one", cookieSentBy(first));
        assertEquals("sid=two", cookieSentBy(second));
        assertNull(cookieSentBy(client.newSession()));
        assertNull(cookieSentBy(first.newSession()));
    }

    @Test
    void anInvalidSeededCookieIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> client.newSession(List.of(GraphQLSession.Cookie.of("a b", "v"))));
        assertThrows(IllegalArgumentException.class, () -> client.newSession(List.of(GraphQLSession.Cookie.of("a", "x;y"))));
    }

    @Test
    void aLiveSessionAddsAndRemovesSingleCookies() {
        setCookie = null;
        GraphQLSession session = client.newSession(List.of(GraphQLSession.Cookie.of("sid", "one"), GraphQLSession.Cookie.of("consent", "yes")));
        assertEquals("sid=one; consent=yes", cookieSentBy(session));

        // tag::mutate[]
        session.addCookie(GraphQLSession.Cookie.of("sid", "two"));
        session.removeCookie("consent");

        assertEquals("sid=two", cookieSentBy(session));
        // end::mutate[]

        session.addCookie(GraphQLSession.Cookie.of("scoped", "1", "/graphql"));
        session.addCookie(GraphQLSession.Cookie.of("scoped", "2", "/other"));
        session.removeCookie("scoped", "/other");
        session.removeCookie("absent");
        assertEquals("scoped=1; sid=two", cookieSentBy(session));
        assertNull(cookieSentBy(client.newSession()));
    }

    @Test
    void anInvalidAddedCookieIsRejectedAndChangesNothing() {
        setCookie = null;
        GraphQLSession session = client.newSession(List.of(GraphQLSession.Cookie.of("sid", "one")));

        assertThrows(IllegalArgumentException.class, () -> session.addCookie(GraphQLSession.Cookie.of("a b", "v")));
        assertThrows(IllegalArgumentException.class, () -> session.addCookie(GraphQLSession.Cookie.of("a", "v", "relative")));
        assertEquals("sid=one", cookieSentBy(session));
    }
}
