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
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail

// Starts the application of a fixture environment, runs a query against the bound schema, or expects the startup to fail
// with a SchemaBindingException. Shared by the tests that bind a fixture and look at the result or at the failure; it uses
// no reflection, so it also runs in the native image.

/** Starts the application of the environment, runs the query against the bound schema and closes the application. The query must not return errors. */
fun runQuery(environment: String, query: String): Any? = runQuery(emptyMap(), environment, query)

/** Starts the application of the environment with the properties, runs the query against the bound schema and closes the application. The query must not return errors. */
fun runQuery(properties: Map<String, Any>, environment: String, query: String): Any? =
    ApplicationContext.run(properties, environment).use { context ->
        val schema = context.getBean(GraphQLSchema::class.java)
        val result = GraphQL.newGraphQL(schema).build().execute(query)
        assertTrue(result.errors.isEmpty(), result.errors.toString())
        result.getData<Any>()
    }

/** Expects the startup of the environment to fail, and returns the [SchemaBindingException] in the cause chain of the failure. */
fun failure(environment: String): SchemaBindingException = failure(emptyMap(), environment)

/** Expects the startup of the environment with the properties to fail, and returns the [SchemaBindingException] in the cause chain of the failure. */
fun failure(properties: Map<String, Any>, environment: String): SchemaBindingException =
    failure { runQuery(properties, environment, "{ __typename }") }

/** Expects the startup to fail, and returns the [SchemaBindingException] in the cause chain of the failure. */
fun failure(startup: () -> Unit): SchemaBindingException =
    assertThrows(Exception::class.java) { startup() }.bindingFailure()

/** The first [SchemaBindingException] in the cause chain of the throwable; fails when there is none. */
fun Throwable.bindingFailure(): SchemaBindingException =
    generateSequence(this) { cause -> cause.cause?.takeIf { it !== cause } }
        .filterIsInstance<SchemaBindingException>()
        .firstOrNull() ?: fail { "no SchemaBindingException in the cause chain of $this" }
