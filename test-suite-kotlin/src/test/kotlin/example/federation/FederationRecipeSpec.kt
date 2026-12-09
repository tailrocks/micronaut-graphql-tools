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
package example.federation

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.security.GraphQLSecurity
import io.micronaut.security.authentication.Authentication
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

abstract class FederationRecipeSpec {

    private val prefix = "micronaut.graphql.tools."

    // tag::settings[]
    private val settings = mapOf(
        "${prefix}allow.inert-directives" to listOf("key"),
        "${prefix}allow.unreachable" to listOf("Order")
    )
    // end::settings[]

    private val operator = Authentication.build("operator", listOf("ROLE_ADMIN", "ROLE_BILLING"))

    protected fun execute(context: ApplicationContext, query: String, variables: Map<String, Any> = emptyMap()): ExecutionResult =
        GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            .execute(
                ExecutionInput.newExecutionInput().query(query).variables(variables)
                    .graphQLContext(mapOf<String, Any>(GraphQLSecurity.AUTHENTICATION_KEY to operator)).build()
            )

    protected fun suiteSettings(): Map<String, Any> = settings

    // tag::entities-query[]
    @Test
    fun `entities resolves representations in order`() {
        ApplicationContext.run(settings, FEDERATION).use { context ->
            val result = execute(
                context,
                "query (\$representations: [_Any!]!) { _entities(representations: \$representations) {" +
                    " __typename ... on Product { id name } ... on Order { id total } } }",
                mapOf(
                    "representations" to listOf(
                        mapOf("__typename" to "Order", "id" to "o1"),
                        mapOf("__typename" to "Product", "id" to "p1")
                    )
                )
            )
            assertTrue(result.errors.isEmpty(), result.errors.toString())
            assertEquals(
                mapOf(
                    "_entities" to listOf(
                        mapOf("__typename" to "Order", "id" to "o1", "total" to 42),
                        mapOf("__typename" to "Product", "id" to "p1", "name" to "Product p1")
                    )
                ),
                result.getData<Any>()
            )
        }
    }
    // end::entities-query[]

    // tag::strict[]
    @Test
    fun `strict mode needs the two allow settings`() {
        assertFindings(mapOf("${prefix}allow.unreachable" to listOf("Order")), "unwired-directive")
        assertFindings(mapOf("${prefix}allow.inert-directives" to listOf("key")), "unreachable-type")
    }
    // end::strict[]

    private fun assertFindings(properties: Map<String, Any>, code: String) {
        var e: Throwable = assertThrows(Exception::class.java) { ApplicationContext.run(properties, FEDERATION).close() }
        while (e !is SchemaBindingException && e.cause != null && e.cause !== e) {
            e = e.cause!!
        }
        assertTrue(e is SchemaBindingException, e.toString())
        assertTrue(e.message!!.contains(code), e.message)
    }
}
