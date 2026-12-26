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
package example.library;

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.exceptions.BeanInstantiationException;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.exceptions.SchemaBindingException;
import io.micronaut.graphql.tools.manifest.BindingManifest;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneratedBindingsBehaviorTest {

    private static Map<String, Object> data(ApplicationContext context, String query) {
        ExecutionResult result = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build().execute(query);
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        return result.getData();
    }

    private static Map<String, Object> execute(ApplicationContext context, String query) {
        return GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build().execute(query).toSpecification();
    }

    @Test
    void aStrictSchemaFingerprintMismatchFailsStartup() {
        BeanInstantiationException failure = assertThrows(BeanInstantiationException.class, () -> {
            try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.mismatch", true))) {
                context.getBean(GraphQLSchema.class);
            }
        });
        Throwable cause = failure;
        while (!(cause instanceof SchemaBindingException) && cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        assertTrue(cause instanceof SchemaBindingException, cause.toString());
        SchemaBindingException bindingFailure = (SchemaBindingException) cause;
        assertEquals(BindingCode.GENERATED_SCHEMA_MISMATCH, bindingFailure.getCode());
        assertTrue(bindingFailure.getMessage().contains("does not match the runtime schema"), bindingFailure.getMessage());
    }

    @Test
    void aNonStrictFingerprintMismatchUsesTheOrdinaryBinder() {
        try (ApplicationContext indexed = ApplicationContext.run();
             ApplicationContext fallback = ApplicationContext.run(Map.of(
                     "micronaut.graphql.tools.strict", false,
                     "test.generated-bindings.mismatch", true))) {
            String query = "{ book(id: \"b1\") { id title summary } }";
            Map<String, Object> indexedData = data(indexed, query);
            Map<String, Object> fallbackData = data(fallback, query);
            assertEquals(indexedData, fallbackData);
            assertEquals("Engines", ((Map<?, ?>) fallbackData.get("book")).get("title"));
            assertTrue(fallback.getBean(BindingManifest.class).getGeneratedBindingsProjection().isEmpty());
            assertTrue(fallback.getBean(BindingManifest.class).getSelectedGeneratedBindingsProjection().isEmpty());
        }
    }

    @Test
    void aCandidateWithAWrongArgumentPlanFallsBackToTheOrdinaryMethodFetcher() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.plan-mismatch", true))) {
            assertEquals("Engines", ((Map<?, ?>) data(context, "{ book(id: \"b1\") { title } }").get("book")).get("title"));
            BindingManifest manifest = context.getBean(BindingManifest.class);
            assertTrue(manifest.getGeneratedBindingsProjection().stream()
                    .anyMatch(line -> line.startsWith("Query.book -> root ; ") && line.contains("ARGUMENT:wrong")));
            assertFalse(manifest.getSelectedGeneratedBindingsProjection().stream()
                    .anyMatch(line -> line.startsWith("Query.book -> root ; ")));
        }
    }

    @Test
    void aCandidateWithAWrongJvmSignatureFallsBackToTheOrdinaryMethodFetcher() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.signature-mismatch", true))) {
            assertEquals("Engines", ((Map<?, ?>) data(context, "{ book(id: \"b1\") { title } }").get("book")).get("title"));
            assertFalse(context.getBean(BindingManifest.class).getSelectedGeneratedBindingsProjection().stream()
                    .anyMatch(line -> line.startsWith("Query.book -> root ; ")));
        }
    }

    @Test
    void aReplacedGeneratedContractBeanReceivesTheGeneratedCall() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.replaced-resolver", true))) {
            assertEquals("replacement", ((Map<?, ?>) data(context, "{ book(id: \"b1\") { title } }").get("book")).get("title"));
        }
    }

    @Test
    void anErrorThatTheGeneratedCallThrowsIsAnErrorOfItsField() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.failing-resolver", true))) {
            Map<String, Object> response = execute(context, "{ book(id: \"b1\") { title } }");
            assertEquals(Collections.singletonMap("book", null), response.get("data"));
            assertEquals(1, ((List<?>) response.get("errors")).size());
            assertTrue(context.getBean(BindingManifest.class).getSelectedGeneratedBindingsProjection().stream()
                    .anyMatch(line -> line.startsWith("Query.book -> root ; ")), "the generated call ran the resolver");
        }
    }

    @Test
    void generatedCallsStillReachAdvisedResolvers() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.advised-resolver", true))) {
            assertEquals("advised: Cosmos (1980) by Carl",
                    ((Map<?, ?>) data(context, "{ book(id: \"b2\") { summary } }").get("book")).get("summary"));
        }
    }

    @Test
    void aQueryAnswersTheSameWithAndWithoutTheGeneratedBindingIndex() {
        String[] queries = {
                "{ book(id: \"b1\") { id title subtitle genre year } }",
                "{ books(filter: { genre: SCIENCE }) { title } }",
                "{ book(id: \"b1\") { author { name born } } }",
                "{ book(id: \"b1\") { reviews(first: 1) { id stars text } } }",
                "{ search(text: \"Engines\") { __typename ... on Book { title } ... on Author { name } } }",
                "{ book(id: \"b1\") { noSuchField } }"
        };
        try (ApplicationContext indexed = ApplicationContext.run();
             ApplicationContext ordinary = ApplicationContext.run(Map.of(
                     "micronaut.graphql.tools.strict", false,
                     "test.generated-bindings.mismatch", true))) {
            assertFalse(indexed.getBean(BindingManifest.class).getSelectedGeneratedBindingsProjection().isEmpty());
            assertTrue(ordinary.getBean(BindingManifest.class).getSelectedGeneratedBindingsProjection().isEmpty());
            for (String query : queries) {
                assertEquals(execute(ordinary, query), execute(indexed, query), query);
            }
        }
    }

    @Test
    void aFieldDecoratorGuardsGeneratedResolverAndPropertyFetchers() {
        try (ApplicationContext context = ApplicationContext.run(Map.of("test.generated-bindings.guard", true))) {
            BindingManifest manifest = context.getBean(BindingManifest.class);
            assertTrue(manifest.getSelectedGeneratedBindingsProjection().stream().anyMatch(line -> line.startsWith("Book.summary -> ")));
            assertTrue(manifest.getSelectedGeneratedBindingsProjection().stream().anyMatch(line -> line.startsWith("Book.title -> ")));
            GraphQL graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
            for (String field : new String[] {"summary", "title"}) {
                String query = "{ book(id: \"b1\") { " + field + " } }";
                ExecutionResult anonymous = graphQL.execute(query);
                assertEquals(1, anonymous.getErrors().size(), anonymous.getErrors().toString());
                assertTrue(anonymous.getErrors().get(0).getMessage().contains("UNAUTHENTICATED"), field);
                ExecutionResult authorized = graphQL.execute(ExecutionInput.newExecutionInput(query)
                        .graphQLContext(Map.of(GuardingFieldDecorator.AUTHORIZED, true)).build());
                assertTrue(authorized.getErrors().isEmpty(), authorized.getErrors().toString());
                Map<String, Object> authorizedData = authorized.getData();
                assertTrue(((Map<?, ?>) authorizedData.get("book")).containsKey(field));
            }
        }
    }
}
