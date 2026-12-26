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
package example.protection;

import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.runtime.server.EmbeddedServer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** A {@code GraphQLProtectionListener} bean hears what each operation measures and what a limit rejects. */
class MeasurementLogTest {

    @Test
    void aListenerHearsTheNumbersAndTheRejection() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class,
                Map.of("micronaut.server.port", -1, "micronaut.graphql.tools.protection.max-complexity", 2),
                MeasurementLog.ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            post(client, "query Small { allBooks { id } }");
            String large = post(client, "query Large { allBooks { id title } }");

            assertFalse(large.contains("\"data\""), large);
            assertEquals(List.of(
                    "measured Small depth=2 complexity=2",
                    "measured Large depth=2 complexity=3",
                    "rejected Large max-complexity=2"), server.getApplicationContext().getBean(MeasurementLog.class).lines());
        }
    }

    private static String post(HttpClient client, String query) {
        return client.toBlocking().retrieve(
                HttpRequest.POST("/graphql", Map.of("query", query)).contentType(MediaType.APPLICATION_JSON), String.class);
    }

}
