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
package example.support

import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.exceptions.SchemaBindingException

/**
 * Starts the application of a fixture environment, runs a query against the bound schema, or expects the startup to
 * fail with a SchemaBindingException. Shared by the specs that bind a fixture and look at the result or at the failure.
 */
final class BindingHarness {

    private BindingHarness() {
    }

    /** Starts the application of the environment, runs the query against the bound schema and closes the application. The query must not return errors. */
    static Object run(String environment, String query) {
        run([:], environment, query)
    }

    /** Starts the application of the environment with the properties, runs the query against the bound schema and closes the application. The query must not return errors. */
    static Object run(Map<String, Object> properties, String environment, String query) {
        ApplicationContext context = ApplicationContext.run(properties, environment)
        try {
            def result = GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build().execute(query)
            assert result.errors.isEmpty(): result.errors.toString()
            return result.getData()
        } finally {
            context.close()
        }
    }

    /** Expects the startup of the environment to fail, and returns the SchemaBindingException in the cause chain of the failure. */
    static SchemaBindingException failure(String environment) {
        failure([:], environment)
    }

    /** Expects the startup of the environment with the properties to fail, and returns the SchemaBindingException in the cause chain of the failure. */
    static SchemaBindingException failure(Map<String, Object> properties, String environment) {
        failure { run(properties, environment, '{ __typename }') }
    }

    /** Expects the startup to fail, and returns the SchemaBindingException in the cause chain of the failure. */
    static SchemaBindingException failure(Closure<?> startup) {
        try {
            startup()
        } catch (Exception e) {
            return bindingFailure(e)
        }
        throw new AssertionError('the startup was expected to fail, but it succeeded')
    }

    /** The first SchemaBindingException in the cause chain of the throwable, for a spec that catches the failure with thrown(); fails when there is none. */
    static SchemaBindingException bindingFailure(Throwable thrown) {
        Throwable cause = thrown
        while (!(cause instanceof SchemaBindingException) && cause.cause != null && !cause.cause.is(cause)) {
            cause = cause.cause
        }
        assert cause instanceof SchemaBindingException: thrown.toString()
        (SchemaBindingException) cause
    }
}
