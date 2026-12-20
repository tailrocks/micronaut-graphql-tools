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

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): automatic persisted queries over POST and over GET with a hash and no
// query, and an allow-list from a file and from a store bean of the application (#1839).
class PersistedQueriesTest {

    private static final String QUERY = "{ persistedHello }";
    private static final String HASH = "29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41";
    private static final String EXTENSIONS = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"" + HASH + "\"}}";

    private static EmbeddedServer start(String mode, String location, String... environments) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("micronaut.server.port", -1);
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
}
