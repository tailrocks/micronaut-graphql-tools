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
package example.federation;

import graphql.ExecutionResult;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): a subgraph that serves _service and _entities, with strict mode at its default.
// The caller of these tests is an operator that the guards of the recipe let through; FederationSecurityTest has the other callers.
class FederationTest extends FederationRecipeSpec {

    @Test
    void theServiceFieldReturnsTheSdlOfTheSubgraph() {
        try (ApplicationContext context = ApplicationContext.run(suiteSettings(), FederationFixtures.FEDERATION)) {
            ExecutionResult result = execute(context, "{ _service { sdl } }", Map.of());
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
            String sdl = (String) ((Map<?, ?>) ((Map<?, ?>) result.getData()).get("_service")).get("sdl");
            assertTrue(sdl.contains("type Product @key(fields : \"id\")"), sdl);
            assertTrue(sdl.contains("type Order @key(fields : \"id\")"), sdl);
        }
    }

    @Test
    void theRegularFieldsStillWork() {
        try (ApplicationContext context = ApplicationContext.run(suiteSettings(), FederationFixtures.FEDERATION)) {
            ExecutionResult result = execute(context, "{ product(id: \"p2\") { id name } }", Map.of());
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
            assertEquals(Map.of("product", Map.of("id", "p2", "name", "Product p2")), result.getData());
        }
    }

    @Test
    void invalidRepresentationsAreErrors() {
        try (ApplicationContext context = ApplicationContext.run(suiteSettings(), FederationFixtures.FEDERATION)) {
            String query = "query ($r: [_Any!]!) { _entities(representations: $r) { __typename } }";
            List<Object> huge = new java.util.ArrayList<>();
            for (int i = 0; i < 101; i++) {
                huge.add(Map.of("__typename", "Product", "id", "p" + i));
            }
            for (List<?> representations : List.<List<?>>of(
                    List.of("Product"),
                    List.of(Map.of("id", "p1")),
                    List.of(Map.of("__typename", 7, "id", "p1")),
                    List.of(Map.of("__typename", "Unknown", "id", "p1")),
                    huge)) {
                ExecutionResult result = execute(context, query, Map.of("r", representations));
                assertFalse(result.getErrors().isEmpty(), representations.toString());
            }
        }
    }

}
