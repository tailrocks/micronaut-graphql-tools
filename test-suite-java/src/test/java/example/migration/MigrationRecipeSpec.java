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
package example.migration;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.exceptions.SchemaBindingException;
import io.micronaut.graphql.tools.manifest.BindingManifest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

abstract class MigrationRecipeSpec {

    protected static ExecutionResult execute(Map<String, Object> properties, String environment, String query) {
        try (ApplicationContext context = ApplicationContext.run(properties, environment)) {
            GraphQLSchema schema = context.getBean(GraphQLSchema.class);
            return GraphQL.newGraphQL(schema).build().execute(query);
        }
    }

    protected static String failureCode(Map<String, Object> properties, String environment) {
        Throwable e = assertThrows(Exception.class, () -> execute(properties, environment, "{ __typename }"));
        while (!(e instanceof SchemaBindingException) && e.getCause() != null && e.getCause() != e) {
            e = e.getCause();
        }
        assertTrue(e instanceof SchemaBindingException, e.toString());
        String message = e.getMessage();
        return message.substring(1, message.indexOf(']'));
    }

    // tag::recipe[]
    @Test
    void theMigrationSettingsTurnAFailureIntoAFindingInTheManifest() {
        assertEquals("unreachable-type", failureCode(Map.of(), MigrationFixtures.FINDINGS));

        Map<String, Object> settings = Map.of(
                "micronaut.graphql.tools.strict", false,
                "micronaut.graphql.tools.checks.unwired-directive", "fail",
                "micronaut.graphql.tools.checks.root-method-several-operations", "fail",
                "micronaut.graphql.tools.precedence", "resolver-first",
                "micronaut.graphql.tools.manifest.enabled", true);
        try (ApplicationContext context = ApplicationContext.run(settings, MigrationFixtures.FINDINGS)) {
            context.getBean(GraphQLSchema.class);

            List<String> lines = context.getBean(BindingManifest.class).getLines();
            assertTrue(lines.stream().anyMatch(line -> line.startsWith("!unreachable-type ")), lines.toString());
        }
    }
    // end::recipe[]
}
