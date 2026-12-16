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
package example.models;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.exceptions.SchemaBindingException;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static example.support.BindingHarness.failure;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): a hand-written class and a record implement the open model interface of an
// interfaceTypes type, and both bind through the introspection of the interface.
class OpenModelTest {

    private static final String INERT = "micronaut.graphql.tools.allow.inert-directives";

    private static ExecutionResult execute(ApplicationContext context, String query) {
        return GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build().execute(query);
    }

    @Test
    void aHandWrittenClassAndARecordBindThroughTheInterface() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(INERT, List.of("open")), OpenModelFixtures.OPEN)) {
            ExecutionResult result = execute(context, "{ entities { id name nickname tags } }");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
            Map<String, Object> wrapped = new HashMap<>();
            wrapped.put("id", "w-1");
            wrapped.put("name", "wrapped w-1");
            wrapped.put("nickname", null);
            wrapped.put("tags", List.of("wrapped"));
            Map<String, Object> data = result.getData();
            assertEquals(List.of(wrapped, Map.of("id", "s-1", "name", "snap", "nickname", "sn", "tags", List.of("a", "b"))), data.get("entities"));
        }
    }

    @Test
    void aGetterThatOnlyTheImplementationDeclaresIsNotAProperty() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(INERT, List.of("open")), OpenModelFixtures.OPEN)) {
            ExecutionResult result = execute(context, "{ entities { source } }");
            assertEquals(1, result.getErrors().size(), result.getErrors().toString());
            assertTrue(result.getErrors().get(0).getMessage().contains("source"), result.getErrors().toString());
        }
    }

    @Test
    void aTypeResolverReadsTheMemberThatOnlyTheImplementationDeclares() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(INERT, List.of("open")), OpenModelFixtures.RESOLVED)) {
            ExecutionResult result = execute(context, "{ entities { id source } }");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
            Map<String, Object> data = result.getData();
            assertEquals(List.of(Map.of("id", "w-1", "source", "remote"), Map.of("id", "s-1", "source", "local")), data.get("entities"));
        }
    }

    @Test
    void theMarkerDirectiveNeedsToBeInertOrWired() {
        SchemaBindingException failure = failure(OpenModelFixtures.UNLISTED);
        assertEquals(BindingCode.UNWIRED_DIRECTIVE, failure.getCode());
        assertTrue(failure.getMessage().contains("@open (Entity)"), failure.getMessage());
    }

}
