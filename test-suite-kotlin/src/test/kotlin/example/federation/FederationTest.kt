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

import io.micronaut.context.ApplicationContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Runs on the JVM and as a native binary (nativeTest): a subgraph that serves _service and _entities, with strict mode at its default.
// The caller of these tests is an operator that the guards of the recipe let through; FederationSecurityTest has the other callers.
class FederationTest : FederationRecipeSpec() {

    @Test
    fun `the service field returns the sdl of the subgraph`() {
        ApplicationContext.run(suiteSettings(), FEDERATION).use { context ->
            val result = execute(context, "{ _service { sdl } }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())
            val data = checkNotNull(result.getData<Map<String, Map<String, String>>>()) { "the response has no data" }
            val sdl = checkNotNull(data["_service"]?.get("sdl")) { "the response has no _service.sdl: $data" }
            assertTrue(sdl.contains("type Product @key(fields : \"id\")"), sdl)
            assertTrue(sdl.contains("type Order @key(fields : \"id\")"), sdl)
        }
    }

    @Test
    fun `the regular fields still work`() {
        ApplicationContext.run(suiteSettings(), FEDERATION).use { context ->
            val result = execute(context, "{ product(id: \"p2\") { id name } }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())
            assertEquals(mapOf("product" to mapOf("id" to "p2", "name" to "Product p2")), result.getData<Any>())
        }
    }

    @Test
    fun `invalid representations are errors`() {
        ApplicationContext.run(suiteSettings(), FEDERATION).use { context ->
            val query = "query (\$r: [_Any!]!) { _entities(representations: \$r) { __typename } }"
            val huge = (0..100).map { mapOf("__typename" to "Product", "id" to "p$it") }
            val invalid = listOf<List<Any>>(
                listOf("Product"),
                listOf(mapOf("id" to "p1")),
                listOf(mapOf("__typename" to 7, "id" to "p1")),
                listOf(mapOf("__typename" to "Unknown", "id" to "p1")),
                huge
            )
            invalid.forEach { representations ->
                assertFalse(execute(context, query, mapOf("r" to representations)).errors.isEmpty(), representations.toString())
            }
        }
    }

}
