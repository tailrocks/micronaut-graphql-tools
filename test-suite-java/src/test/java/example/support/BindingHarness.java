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
package example.support;

import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.exceptions.SchemaBindingException;
import org.junit.jupiter.api.function.Executable;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Starts the application of a fixture environment, runs a query against the bound schema, or expects the startup to
 * fail with a {@link SchemaBindingException}. Shared by the tests that bind a fixture and look at the result or at the
 * failure; it uses no reflection, so it also runs in the native image.
 */
public final class BindingHarness {

    private BindingHarness() {
    }

    /**
     * Starts the application of the environment, runs the query against the bound schema and closes the application.
     *
     * @return the data of the result; the query must not return errors
     */
    public static Object run(String environment, String query) {
        return run(Map.of(), environment, query);
    }

    /**
     * Starts the application of the environment with the properties, runs the query against the bound schema and
     * closes the application.
     *
     * @return the data of the result; the query must not return errors
     */
    public static Object run(Map<String, Object> properties, String environment, String query) {
        try (ApplicationContext context = ApplicationContext.run(properties, environment)) {
            GraphQLSchema schema = context.getBean(GraphQLSchema.class);
            ExecutionResult result = GraphQL.newGraphQL(schema).build().execute(query);
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
            return result.getData();
        }
    }

    /**
     * Expects the startup of the environment to fail.
     *
     * @return the {@link SchemaBindingException} in the cause chain of the failure
     */
    public static SchemaBindingException failure(String environment) {
        return failure(Map.of(), environment);
    }

    /**
     * Expects the startup of the environment with the properties to fail.
     *
     * @return the {@link SchemaBindingException} in the cause chain of the failure
     */
    public static SchemaBindingException failure(Map<String, Object> properties, String environment) {
        return failure(() -> run(properties, environment, "{ __typename }"));
    }

    /**
     * Expects the startup to fail.
     *
     * @return the {@link SchemaBindingException} in the cause chain of the failure
     */
    public static SchemaBindingException failure(Executable startup) {
        return bindingFailure(assertThrows(Exception.class, startup));
    }

    /**
     * @return the first {@link SchemaBindingException} in the cause chain of the throwable; fails when there is none
     */
    public static SchemaBindingException bindingFailure(Throwable thrown) {
        Throwable cause = thrown;
        while (!(cause instanceof SchemaBindingException) && cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return assertInstanceOf(SchemaBindingException.class, cause, thrown::toString);
    }
}
