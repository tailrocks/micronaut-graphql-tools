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
package example.discovery

import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.discovery.SchemaDiscovery
import io.micronaut.graphql.tools.internal.discovery.SchemaDiscoveryFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// Runs on the JVM and as a native binary (nativeTest): the schema files are found from the index
// META-INF/micronaut-graphql-tools/schema-index.txt, which the graphqlSchemaIndex task writes at build time.
class SchemaDiscoveryTest {

    private val locations = listOf("classpath:discovery/**/*.graphqls")

    @Test
    fun `the index finds the schema files and the implicit roots apply`() {
        val loaded = SchemaDiscovery.discover(locations, javaClass.classLoader, true)

        assertEquals(listOf("discovery/query.graphqls", "discovery/types/library.graphqls"), loaded.read())
        val registry = loaded.registry()
        SchemaSources.addImplicitRoots(registry)
        assertTrue(registry.getType("Library").isPresent)
        assertEquals("Query", registry.schemaDefinition().orElseThrow().operationTypeDefinitions[0].typeName.name)
    }

    @Test
    fun `the default strategy reads the same files whatever the runtime`() {
        assertEquals(
            SchemaDiscovery.discover(locations, javaClass.classLoader, true).read(),
            SchemaDiscovery.discover(locations, javaClass.classLoader).read(),
        )
    }

    @Test
    fun `the expected files that match the index start the discovery`() {
        assertEquals(
            listOf("discovery/query.graphqls", "discovery/types/library.graphqls"),
            SchemaDiscovery.discover(
                locations, javaClass.classLoader, true, null,
                listOf("discovery/types/library.graphqls", "/discovery/query.graphqls"),
            ).read(),
        )
    }

    @Test
    fun `an expected list that differs from the index fails with one message`() {
        val e = assertThrows(Exception::class.java) {
            SchemaDiscovery.discover(
                locations, javaClass.classLoader, true, null,
                listOf("discovery/query.graphqls", "discovery/orders.graphqls"),
            )
        }

        assertTrue(
            e.message.orEmpty().contains("missing [discovery/orders.graphqls]; unexpected [discovery/types/library.graphqls]"),
            e.message,
        )
    }

    @Test
    fun `a roomy token limit reads the schema from the index`() {
        assertEquals(
            listOf("discovery/query.graphqls", "discovery/types/library.graphqls"),
            SchemaDiscovery.discover(locations, javaClass.classLoader, true, 1000).read(),
        )
    }

    @Test
    fun `a file over the token limit fails and names the key and the limit`() {
        val e = assertThrows(Exception::class.java) {
            SchemaDiscovery.discover(locations, javaClass.classLoader, true, 5)
        }

        assertTrue(e.message.orEmpty().contains(MAX_TOKENS), e.message)
        assertTrue(e.message.orEmpty().contains("5 tokens"), e.message)
    }

    @Test
    fun `the configured token limit reaches the discovery of the application`() {
        fun properties(limit: Int): Map<String, Any> = mapOf(
            "micronaut.graphql.tools.schema.locations" to locations,
            MAX_TOKENS to limit,
        )
        ApplicationContext.run(properties(1000)).use {
            assertTrue(discovered(it).getType("Library").isPresent)
        }
        val e = assertThrows(Exception::class.java) {
            ApplicationContext.run(properties(5)).use { discovered(it) }
        }
        val messages = generateSequence<Throwable>(e) { it.cause }.take(20).joinToString("\n") { it.message ?: "" }
        assertTrue(messages.contains(MAX_TOKENS), messages)
        assertTrue(messages.contains("5 tokens"), messages)
    }

    // The suite defines its own TypeDefinitionRegistry beans, which make the discovered one a missing bean: call the factory method with the bound configuration.
    private fun discovered(context: ApplicationContext): TypeDefinitionRegistry =
        SchemaDiscoveryFactory().discoveredTypeDefinitionRegistry(context, context.getBean(GraphQLToolsConfiguration::class.java))

    private companion object {
        const val MAX_TOKENS = "micronaut.graphql.tools.schema.max-tokens"
    }

}
