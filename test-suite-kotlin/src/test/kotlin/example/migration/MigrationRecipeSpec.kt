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
package example.migration

import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.manifest.BindingManifest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

abstract class MigrationRecipeSpec {

    protected fun execute(properties: Map<String, Any>, environment: String, query: String): ExecutionResult =
        ApplicationContext.run(properties, environment).use { context ->
            val schema = context.getBean(GraphQLSchema::class.java)
            GraphQL.newGraphQL(schema).build().execute(query)
        }

    protected fun failureCode(properties: Map<String, Any>, environment: String): String {
        var e: Throwable = assertThrows(Exception::class.java) { execute(properties, environment, "{ __typename }") }
        while (e !is SchemaBindingException && e.cause != null && e.cause !== e) {
            e = e.cause!!
        }
        assertTrue(e is SchemaBindingException, e.toString())
        val message = e.message!!
        return message.substring(1, message.indexOf(']'))
    }

    // tag::recipe[]
    @Test
    fun `the migration settings turn a failure into a finding in the manifest`() {
        assertEquals("unreachable-type", failureCode(mapOf(), FINDINGS))

        val settings = mapOf(
            "micronaut.graphql.tools.strict" to false,
            "micronaut.graphql.tools.checks.unwired-directive" to "fail",
            "micronaut.graphql.tools.checks.root-method-several-operations" to "fail",
            "micronaut.graphql.tools.precedence" to "resolver-first",
            "micronaut.graphql.tools.manifest.enabled" to true
        )
        ApplicationContext.run(settings, FINDINGS).use { context ->
            context.getBean(GraphQLSchema::class.java)

            val lines = context.getBean(BindingManifest::class.java).lines
            assertTrue(lines.any { it.startsWith("!unreachable-type ") }, lines.toString())
        }
    }
    // end::recipe[]
}
