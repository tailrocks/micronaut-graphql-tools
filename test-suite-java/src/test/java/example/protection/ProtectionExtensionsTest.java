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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A {@code FieldComplexityCalculator} bean weights the complexity limit, and a {@code GraphQLProtectionListener} bean hears the numbers. */
class ProtectionExtensionsTest {

    @Test
    void aCalculatorWeightsTheLimitAndAListenerHearsTheNumbers() {
        try (EmbeddedServer server = ApplicationContext.run(EmbeddedServer.class,
                Map.of("micronaut.server.port", -1, "micronaut.graphql.tools.protection.max-complexity", 10),
                ProtectionExtensionsFactory.ENVIRONMENT);
             HttpClient client = server.getApplicationContext().createBean(HttpClient.class, server.getURL())) {
            MeasurementLog log = server.getApplicationContext().getBean(MeasurementLog.class);

            // 1 + 2 * 1 within the limit; 1 + 50 * 1 over it
            assertTrue(post(client, "query Small { recentBooks(limit: 2) { id } }").contains("\"recentBooks\""));
            String large = post(client, "query Large { recentBooks(limit: 50) { id } }");
            assertFalse(large.contains("\"data\""), large);
            assertTrue(large.contains("51"), large);
            // a page size of Integer.MAX_VALUE does not wrap the cost: it is capped, so the limit still rejects it
            assertFalse(post(client, "query Huge { recentBooks(limit: 2147483647) { id } }").contains("\"data\""));
            // a chain of fragments that each spread the next one twice doubles its fields at every step: 15 steps expand to 2^15 fields,
            // more than the bound and less than the 100,000 that graphql-java 26 rejects in validation, so the decorator is what rejects it
            StringBuilder chain = new StringBuilder("query Chain { ...F0 }");
            for (int i = 0; i < 14; i++) {
                chain.append(" fragment F").append(i).append(" on Query { ...F").append(i + 1).append(" ...F").append(i + 1).append(" }");
            }
            chain.append(" fragment F14 on Query { allBooks { id } }");
            String expanded = post(client, chain.toString());
            assertFalse(expanded.contains("\"data\""), expanded);
            assertTrue(expanded.contains("expands to more than"), expanded);
            // a field without a limit costs 1 and its children
            assertTrue(post(client, "query Shelf { allBooks { id } }").contains("\"allBooks\""));

            assertEquals(List.of(
                    "measured Small depth=2 complexity=3",
                    "measured Large depth=2 complexity=51",
                    "rejected Large max-complexity=10",
                    "measured Huge depth=2 complexity=1048576",
                    "rejected Huge max-complexity=10",
                    "measured Shelf depth=2 complexity=2"), log.lines());
        }
    }

    private static String post(HttpClient client, String query) {
        return client.toBlocking().retrieve(
                HttpRequest.POST("/graphql", Map.of("query", query)).contentType(MediaType.APPLICATION_JSON), String.class);
    }

}
