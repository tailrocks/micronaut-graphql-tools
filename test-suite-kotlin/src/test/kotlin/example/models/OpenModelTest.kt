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
package example.models

import example.support.failure
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.binding.BindingCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Runs on the JVM and as a native binary (nativeTest): a hand-written class and a data class implement the open model interface of an
// interfaceTypes type, and both bind through the introspection of the interface.
class OpenModelTest {

    private val inert = mapOf<String, Any>("micronaut.graphql.tools.allow.inert-directives" to listOf("open"))

    private fun execute(context: ApplicationContext, query: String): ExecutionResult =
        GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build().execute(query)

    @Test
    fun `a hand-written class and a data class bind through the interface`() {
        ApplicationContext.run(inert, OPEN_MODEL).use { context ->
            val result = execute(context, "{ entities { id name nickname tags } }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())
            assertEquals(
                mapOf(
                    "entities" to listOf(
                        mapOf("id" to "w-1", "name" to "wrapped w-1", "nickname" to null, "tags" to listOf("wrapped")),
                        mapOf("id" to "s-1", "name" to "snap", "nickname" to "sn", "tags" to listOf("a", "b"))
                    )
                ),
                result.getData<Any>()
            )
        }
    }

    @Test
    fun `a getter that only the implementation declares is not a property`() {
        ApplicationContext.run(inert, OPEN_MODEL).use { context ->
            val result = execute(context, "{ entities { source } }")
            assertEquals(1, result.errors.size, result.errors.toString())
            assertTrue(result.errors[0].message.contains("source"), result.errors.toString())
        }
    }

    @Test
    fun `a type resolver reads the member that only the implementation declares`() {
        ApplicationContext.run(inert, OPEN_MODEL_RESOLVED).use { context ->
            val result = execute(context, "{ entities { id source } }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())
            assertEquals(
                mapOf("entities" to listOf(mapOf("id" to "w-1", "source" to "remote"), mapOf("id" to "s-1", "source" to "local"))),
                result.getData<Any>()
            )
        }
    }

    @Test
    fun `the marker directive needs to be inert or wired`() {
        val failure = failure(OPEN_MODEL_UNLISTED)
        assertEquals(BindingCode.UNWIRED_DIRECTIVE, failure.code)
        assertTrue(failure.message.orEmpty().contains("@open (Entity)"), failure.message)
    }
}
