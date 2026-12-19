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
package example.comments

import graphql.GraphQL
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The runtime serves "#" comments as descriptions as graphql-java reads them, the default `raw` of
// micronaut.graphql.tools.schema.comment-descriptions (the TCK scenario comment-descriptions covers `trimmed`). The schema goes
// through the loader and the generator defaults that the runtime binder uses.
class CommentsAsDescriptionsTest {

    private val q = "\"\"\""

    private val sdl = """
        type Query {
          # the hello
          hello(
            # arg
            n: Int
          ): String
          shelf: Shelf
        }
        # A shelf
        #
        # The shelf
        type Shelf {
          # dropped by the blank comment line
          #
          # the name
          name: String
          ${q}sdl wins${q}
          # ignored
          tag: String
          level: Level
        }
        enum Level {
          # low one
          LOW
          ${q}high sdl${q}
          # ignored
          HIGH
        }
    """

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `introspection serves the comments as descriptions with no configuration`() {
        val registry = SchemaSources.load(listOf(SchemaSources.Source("schema.graphqls", sdl))).registry()
        val schema = SchemaGenerator().makeExecutableSchema(registry, RuntimeWiring.MOCKED_WIRING)

        val graphQL = GraphQL.newGraphQL(schema).build()
        val shelf = type(graphQL, "Shelf", "description fields { name description }")
        val query = type(graphQL, "Query", "fields { name description args { name description } }")
        val level = type(graphQL, "Level", "enumValues { name description }")

        assertEquals(" The shelf", shelf["description"])
        assertEquals(
            mapOf("name" to " the name", "tag" to "sdl wins", "level" to ""),
            descriptions(shelf["fields"] as List<Map<String, Any?>>),
        )
        val hello = (query["fields"] as List<Map<String, Any>>).first()
        assertEquals(" the hello", hello["description"])
        assertEquals(" arg", (hello["args"] as List<Map<String, Any>>).first()["description"])
        assertEquals(
            mapOf("LOW" to " low one", "HIGH" to "high sdl"),
            descriptions(level["enumValues"] as List<Map<String, Any?>>),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun type(graphQL: GraphQL, name: String, selection: String): Map<String, Any> {
        val result = graphQL.execute("{ __type(name: \"$name\") { $selection } }")
        assertTrue(result.errors.isEmpty(), result.errors.toString())
        return checkNotNull(result.getData<Map<String, Any>>())["__type"] as Map<String, Any>
    }

    private fun descriptions(items: List<Map<String, Any?>>): Map<String, Any> =
        items.associate { it["name"] as String to (it["description"] ?: "") }
}
