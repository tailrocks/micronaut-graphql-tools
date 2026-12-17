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
package example.quickstart

import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

abstract class QuickStartExampleSpec {

    // tag::query[]
    @Test
    fun theFirstQueryReturnsTheBooks() {
        ApplicationContext.run().use { context ->
            val graphQL = context.getBean(GraphQL::class.java)

            val result = graphQL.execute("{ allBooks { id title } }")

            assertTrue(result.errors.isEmpty())
            val data: Map<String, List<Map<String, Any>>> = checkNotNull(result.getData()) { "no data: ${result.errors}" }
            assertEquals("The Fractured Sage", data["allBooks"]?.first()?.get("title"))
        }
    }
    // end::query[]

    // tag::schema-build[]
    @Test
    fun theSchemaBuilds() {
        ApplicationContext.run().use { context ->
            val schema = context.getBean(GraphQLSchema::class.java) // getting it builds the schema

            assertNotNull(schema.queryType.getFieldDefinition("allBooks"))
        }
    }
    // end::schema-build[]
}
