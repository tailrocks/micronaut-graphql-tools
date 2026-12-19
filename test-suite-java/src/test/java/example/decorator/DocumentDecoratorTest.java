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
package example.decorator;

import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A {@code GraphQLDocumentProviderDecorator} bean rejects an operation, and the rejection reaches the HTTP response. */
class DocumentDecoratorTest {

    @Test
    void aDecoratorRejectsAnOperationOnEveryRequest() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class,
                Map.of("micronaut.server.port", -1), DocumentDecoratorFactory.ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            // the second request is served from the document cache and is judged again
            for (int i = 0; i < 2; i++) {
                String body = post(client, "{ allBooks { id } }");

                assertTrue(body.contains("the shelf is closed"), body);
                assertFalse(body.contains("\"data\""), body);
            }
            // a field selected through a fragment is found too
            assertTrue(post(client, "{ ...shelf } fragment shelf on Query { allBooks { id } }").contains("the shelf is closed"));
            assertTrue(post(client, "{ ... on Query { allBooks { id } } }").contains("the shelf is closed"));
            assertTrue(post(client, "{ recentBooks { id } }").contains("\"recentBooks\""));
        }
    }

    private static String post(HttpClient client, String query) {
        return client.toBlocking().retrieve(
                HttpRequest.POST("/graphql", Map.of("query", query)).contentType(MediaType.APPLICATION_JSON), String.class);
    }

}
