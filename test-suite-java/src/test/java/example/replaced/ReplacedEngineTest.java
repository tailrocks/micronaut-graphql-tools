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
package example.replaced;

import graphql.GraphQL;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guide page "Customization" says what an application {@code GraphQL} bean keeps and loses: the
 * {@code protection} settings are not applied to it, and the library's invocation still refuses a mutation over GET.
 */
class ReplacedEngineTest {

    private static final Map<String, Object> PROPERTIES = Map.of(
            "micronaut.server.port", -1,
            "tck.scenario", "http",
            "micronaut.graphql.tools.protection.introspection", false);

    private static final String INTROSPECTION = "{ __schema { queryType { name } } }";

    @Test
    void theLibraryEngineAppliesTheProtectionSettings() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PROPERTIES);
             HttpClient client = client(server)) {
            String body = post(client, INTROSPECTION);

            assertTrue(body.contains("FieldUndefined"), body);
            assertFalse(body.contains("\"data\""), body);
        }
    }

    @Test
    void anApplicationEngineIgnoresTheProtectionSettings() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PROPERTIES, ReplacedEngineFactory.ENGINE);
             HttpClient client = client(server)) {
            assertEquals(1, server.getApplicationContext().getBeansOfType(GraphQL.class).size());
            assertTrue(post(client, INTROSPECTION).contains("\"queryType\""));
        }
    }

    @Test
    void anApplicationEngineStillRefusesAMutationOverGet() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PROPERTIES, ReplacedEngineFactory.ENGINE);
             HttpClient client = client(server)) {
            HttpClientResponseException refused = assertThrows(HttpClientResponseException.class,
                    () -> get(client, "mutation { httpMutate(value: \"changed\") }"));

            assertEquals(HttpStatus.METHOD_NOT_ALLOWED, refused.getStatus());
            assertEquals("POST", refused.getResponse().getHeaders().get("Allow"));
            assertTrue(get(client, "{ httpMutationCount }").contains("\"httpMutationCount\":0"));
        }
    }

    private static HttpClient client(EmbeddedServer server) {
        return server.getApplicationContext().createBean(HttpClient.class, server.getURL());
    }

    private static String post(HttpClient client, String query) {
        return client.toBlocking().retrieve(
                HttpRequest.POST("/graphql", Map.of("query", query)).contentType(MediaType.APPLICATION_JSON), String.class);
    }

    private static String get(HttpClient client, String query) {
        return client.toBlocking().retrieve(
                HttpRequest.GET("/graphql?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8)), String.class);
    }

}
