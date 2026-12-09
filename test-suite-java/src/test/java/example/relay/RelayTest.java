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
package example.relay;

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

// Runs on the JVM and as a native binary (nativeTest): a Relay connection that is bound to own record types, with strict mode
// at its default.
class RelayTest extends RelayPagingSpec {

    @Test
    void aNegativeFirstAndAHugeFirstAreHandled() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), RelayFixtures.RELAY)) {
            ExecutionResult result = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build()
                    .execute(ExecutionInput.newExecutionInput().query(PAGE).variables(Map.of("first", -1)).build());
            assertFalse(result.getErrors().isEmpty());
            assertEquals(5, ((List<?>) page(context, Integer.MAX_VALUE, null).get("edges")).size());
        }
    }

    @Test
    void anOverflowingCursorIsRejected() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), RelayFixtures.RELAY)) {
            for (String text : List.of("offset:2147483647", "garbage0")) {
                String cursor = java.util.Base64.getEncoder().encodeToString(text.getBytes());
                ExecutionResult result = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build()
                        .execute(ExecutionInput.newExecutionInput().query(PAGE).variables(Map.of("first", 2, "after", cursor)).build());
                assertFalse(result.getErrors().isEmpty(), text);
            }
        }
    }

    @Test
    void aPageAfterTheLastCursorIsEmpty() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), RelayFixtures.RELAY)) {
            String last = (String) ((Map<?, ?>) page(context, 5, null).get("pageInfo")).get("endCursor");
            Map<String, Object> connection = page(context, 2, last);
            assertEquals(List.of(), connection.get("edges"));
            Map<?, ?> pageInfo = (Map<?, ?>) connection.get("pageInfo");
            assertFalse((Boolean) pageInfo.get("hasNextPage"));
            assertNull(pageInfo.get("startCursor"));
            assertNull(pageInfo.get("endCursor"));
        }
    }

}
