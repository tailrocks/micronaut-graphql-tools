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
package example.typeguard

import example.typeguard.model.Fielded
import example.typeguard.model.Typed
import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.security.annotation.Secured
import jakarta.inject.Singleton
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

// A guard directive on an object type guards the generated class only (#1218): an anonymous request still reaches the fields of the type, over
// the Kotlin models of this suite under the selected processor. The warning unenforced-type-guard says so at generation time; this test pins the
// behavior until the decision changes.
class TypeGuardTest {

    @Test
    fun theGeneratedClassCarriesTheGuardAndNoFieldOfItDoes() {
        val introspection = BeanIntrospection.getIntrospection(Typed::class.java)
        assertEquals(listOf("ADMIN"), introspection.annotationMetadata.stringValues(Secured::class.java).toList())
        assertEquals(2, introspection.beanProperties.size)
        introspection.beanProperties.forEach { assertEquals(0, it.annotationMetadata.stringValues(Secured::class.java).size, it.name) }
    }

    @Test
    fun anAnonymousRequestStillReachesTheFieldsOfTheGuardedType() {
        val result = run("{ typed { id secret } }")
        assertTrue(result.errors.isEmpty(), result.errors.toString())
        assertEquals(mapOf("typed" to mapOf("id" to "1", "secret" to "hidden")), result.getData<Map<String, Any?>>())
    }

    @Test
    fun anAnonymousRequestForAGuardedFieldIsStillDenied() {
        val result = run("{ fielded { id secret } }")
        assertEquals(1, result.errors.size, result.errors.toString())
        assertEquals("UNAUTHENTICATED", result.errors[0].extensions?.get("code"), result.errors.toString())
    }

    @Singleton
    @Requires(property = "type-guard.probe", value = "true")
    @GraphQLRootResolver
    class Probe {
        fun typed(): Typed = Typed(id = "1", secret = "hidden")

        fun fielded(): Fielded = Fielded(id = "1", secret = "hidden")
    }

    companion object {
        private lateinit var context: ApplicationContext
        private lateinit var graphQL: GraphQL

        @BeforeAll
        @JvmStatic
        fun start() {
            context = ApplicationContext.run(mapOf(
                "type-guard.probe" to "true",
                "micronaut.graphql.tools.schema.locations" to "classpath:graphql/schema.graphqls,classpath:generator/types.graphqls,classpath:query/query.graphqls",
                "micronaut.graphql.tools.strict" to "false",
                "micronaut.graphql.tools.manifest.enabled" to "false",
                "micronaut.graphql.tools.allow.inert-directives" to "open,admin"))
            graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
        }

        @AfterAll
        @JvmStatic
        fun stop() {
            context.close()
        }

        private fun run(query: String) = graphQL.execute(ExecutionInput.newExecutionInput(query).build())
    }
}
