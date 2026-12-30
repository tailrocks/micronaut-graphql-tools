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
import graphql.schema.GraphQLSchema;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplacedBeansTest {

    private static final Map<String, Object> PORT = Map.of("micronaut.server.port", -1);

    @Test
    void anApplicationSchemaServesTheRequest() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PORT, ReplacedBeansFactory.SCHEMA)) {
            ApplicationContext context = server.getApplicationContext();

            assertEquals(1, context.getBeansOfType(GraphQLSchema.class).size());
            assertNotNull(context.getBean(GraphQLSchema.class).getQueryType().getFieldDefinition("owner"));
            assertTrue(query(context, server).contains("application schema"));
        }
    }

    // the example resolvers need a DataLoader, so an application invocation comes with an application schema
    @Test
    void anApplicationInvocationServesTheRequest() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PORT,
                ReplacedBeansFactory.SCHEMA, ReplacedBeansFactory.INVOCATION)) {
            ApplicationContext context = server.getApplicationContext();

            assertTrue(context.getBean(GraphQLInvocation.class).getClass().getName().contains("ReplacedBeansFactory"));
            assertTrue(query(context, server).contains("application invocation"));
        }
    }

    // an instrumentation can hand on a result whose list of errors is null
    @Test
    void aResultWithoutAListOfErrorsIsAnswered() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PORT,
                ReplacedBeansFactory.SCHEMA, ReplacedBeansFactory.RESULT)) {
            String body = query(server.getApplicationContext(), server);

            assertTrue(body.contains("application instrumentation"), body);
        }
    }

    // a mutation over GET is refused whichever engine the library executes, so also one that the application builds
    @Test
    void aMutationOverGetIsRefusedOnAnApplicationEngine() {
        assertMutationOverGetIsRefused(ReplacedBeansFactory.ENGINE);
    }

    @Test
    void aMutationOverGetIsRefusedOnAPrimaryApplicationEngineWithItsOwnDocumentProvider() {
        assertMutationOverGetIsRefused(ReplacedBeansFactory.PRIMARY_ENGINE);
        assertTrue(ReplacedBeansFactory.PROVIDED.get() > 0, "the application's document provider still parses the document");
    }

    private static void assertMutationOverGetIsRefused(String environment) {
        ReplacedBeansFactory.MUTATIONS.set(0);
        ReplacedBeansFactory.PROVIDED.set(0);
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class, PORT, environment);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            assertEquals(1, server.getApplicationContext().getBeansOfType(GraphQL.class).size());

            HttpClientResponseException refused = assertThrows(HttpClientResponseException.class, () -> client.toBlocking()
                    .exchange(HttpRequest.GET("/graphql?query=" + URLEncoder.encode("mutation { rename }", StandardCharsets.UTF_8)), String.class));
            assertEquals(HttpStatus.METHOD_NOT_ALLOWED, refused.getStatus());
            assertEquals("POST", refused.getResponse().getHeaders().get("Allow"));
            assertEquals(0, ReplacedBeansFactory.MUTATIONS.get(), "no resolver ran");

            HttpResponse<String> read = client.toBlocking().exchange(
                    HttpRequest.GET("/graphql?query=" + URLEncoder.encode("{ owner }", StandardCharsets.UTF_8)), String.class);
            assertTrue(read.body().contains("application engine"), read.body());

            String written = client.toBlocking().retrieve(
                    HttpRequest.POST("/graphql", "{\"query\":\"mutation { rename }\"}").contentType(MediaType.APPLICATION_JSON), String.class);
            assertTrue(written.contains("renamed 1"), written);
            assertEquals(1, ReplacedBeansFactory.MUTATIONS.get());
        }
    }

    private static String query(ApplicationContext context, EmbeddedServer server) {
        try (HttpClient client = context.createBean(HttpClient.class, server.getURL())) {
            return client.toBlocking().retrieve(
                    HttpRequest.POST("/graphql", "{\"query\":\"{ owner }\"}").contentType(MediaType.APPLICATION_JSON), String.class);
        }
    }

}
