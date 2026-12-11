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
package example.guarded

import example.guardedplain.model.PA
import example.guardedplain.model.PD
import example.guardedplain.model.Phased
import graphql.ExecutionInput
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate
import io.micronaut.graphql.tools.security.GraphQLSecurity
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// The hand-written classes that declare their own guard, as the build and the startup require (hand-written-guard-not-declared): the
// guard is the one of the property of the class, under KSP and under kapt (this source set is compiled by both).
@Introspected
class OwnGuardPA(@get:Secured("ADMIN") override val x: Int?) : PA

@Introspected
class OwnGuardPhased(@get:Secured("ADMIN") override val level: Int?) : Phased

@Introspected
class OwnGuardPD(@get:Secured("AUDITOR") override val x: Int?) : PD

@Singleton
@GraphQLRootResolver
@Requires(property = "ownguard.plain.enabled", value = "true")
class OwnGuardQueries {
    @GraphQLSchemaCoordinate("Query.ownGuardPhased")
    fun ownGuardPhased(): OwnGuardPhased = OwnGuardPhased(3)
}

class GuardedHandWrittenOwnGuardTest {

    private fun roles(type: Class<*>, property: String): List<String> =
        BeanIntrospection.getIntrospection(type).getProperty(property).orElseThrow().annotationMetadata
            .stringValues(Secured::class.java).toList()

    @Test
    fun aHandWrittenClassOfASingleLevelGuardedInterfaceIsGuardedByItsOwnProperty() {
        assertEquals(listOf("ADMIN"), roles(OwnGuardPA::class.java, "x"))
    }

    @Test
    fun aHandWrittenClassOfAnInterfaceThatAddsAGuardIsGuardedByItsOwnProperty() {
        assertEquals(listOf("ADMIN"), roles(OwnGuardPhased::class.java, "level"))
    }

    @Test
    fun aHandWrittenClassOfAnInterfaceThatChangesAGuardIsGuardedByTheChangedGuard() {
        assertEquals(listOf("AUDITOR"), roles(OwnGuardPD::class.java, "x"))
    }

    // The runtime check: the guard of the property the hand-written class declares itself is enforced on the query it serves (as in the kapt
    // source set, whose schema and resolver this mirrors).
    private fun ownGuardPhasedLevel(authentication: Authentication?): Pair<Any?, List<Any?>> {
        ApplicationContext.run(
            mapOf(
                "micronaut.graphql.tools.schema.locations" to "classpath:ownguard/schema.graphqls",
                "micronaut.graphql.tools.strict" to "false",
                "ownguard.plain.enabled" to "true",
            ),
        ).use { context ->
            val graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            val builder = ExecutionInput.newExecutionInput("{ ownGuardPhased { level } }")
            if (authentication != null) {
                builder.graphQLContext(mapOf(GraphQLSecurity.AUTHENTICATION_KEY to authentication))
            }
            val result = graphQL.execute(builder.build())
            val data = result.getData<Map<String, Map<String, Any?>>>()
            return data?.get("ownGuardPhased")?.get("level") to result.errors.map { it.extensions?.get("code") }
        }
    }

    @Test
    fun aQueryAgainstAHandWrittenClassWithItsOwnGuardIsRejectedWhenAnonymous() {
        val (level, codes) = ownGuardPhasedLevel(null)
        assertNull(level)
        assertEquals(listOf("UNAUTHENTICATED"), codes)
    }

    @Test
    fun aQueryAgainstAHandWrittenClassWithItsOwnGuardIsForbiddenForACallerWithoutTheRole() {
        val (level, codes) = ownGuardPhasedLevel(Authentication.build("user", listOf("USER")))
        assertNull(level)
        assertEquals(listOf("FORBIDDEN"), codes)
    }

    @Test
    fun aQueryAgainstAHandWrittenClassWithItsOwnGuardIsServedToACallerWithTheRole() {
        val (level, codes) = ownGuardPhasedLevel(Authentication.build("user", listOf("ADMIN")))
        assertEquals(3, level)
        assertEquals(emptyList<Any?>(), codes)
    }
}
