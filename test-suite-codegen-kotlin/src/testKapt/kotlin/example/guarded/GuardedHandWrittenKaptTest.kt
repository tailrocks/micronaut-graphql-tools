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

import example.guarded.model.OpenPhase
import example.guarded.model.OpenStage
import example.guardedplain.model.Phased
import example.guardedplain.model.TaggedMid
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
import io.micronaut.http.annotation.Header
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import jakarta.inject.Singleton
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// Hand-written classes of generated interfaces. This source set is compiled for kapt only: under KSP a hand-written class of a bound
// interface that repeats a property of an interface above it gets an invalid introspection class, which breaks every introspection
// lookup of the module (tracked in its own issue).
@Introspected
class HandOpenStage(@get:Secured("ADMIN") override val level: Int?) : OpenStage

@Introspected
class HandOpenPhase(@get:Secured("ADMIN") override val level: Int?) : OpenPhase

@Introspected
class TaggedHand(override val x: Int?) : TaggedMid

// A hand-written class of a plain interface declares the guard on its own property: the documented workaround for a guard that the
// generated plain interface does not carry to a hand-written class. The annotation is the one the generator writes, in the same use-site form.
@Introspected
class HandPhased(@get:Secured("ADMIN") override val level: Int?) : Phased

@Singleton
@GraphQLRootResolver
@Requires(property = "handwritten.plain.enabled", value = "true")
class HandPhasedQueries {
    @GraphQLSchemaCoordinate("Query.handPhased")
    fun handPhased(): HandPhased = HandPhased(3)
}

// The resolvers serve these classes only for the test that sets the property, because no other context of the suite has these fields.
@Singleton
@GraphQLRootResolver
@Requires(property = "handwritten.enabled", value = "true")
class HandOpenQueries {
    @GraphQLSchemaCoordinate("Query.openStage")
    fun openStage(): OpenStage = HandOpenStage(1)

    @GraphQLSchemaCoordinate("Query.openPhase")
    fun openPhase(): OpenPhase = HandOpenPhase(2)
}

class GuardedHandWrittenKaptTest {

    private fun roles(type: Class<*>, property: String): List<String> =
        BeanIntrospection.getIntrospection(type).getProperty(property).orElseThrow().annotationMetadata
            .stringValues(Secured::class.java).toList()

    // The hand-written class declares the guard itself, as the build and the startup require (hand-written-guard-not-declared).
    @Test
    fun aHandWrittenClassOfABoundInterfaceKeepsTheGuardOfTheBoundProperty() {
        assertEquals(listOf("ADMIN"), roles(HandOpenStage::class.java, "level"))
        assertEquals(listOf("ADMIN"), roles(HandOpenPhase::class.java, "level"))
    }

    @Test
    fun aHandWrittenClassOfAnInterfaceWithRepeatedValuesKeepsAllOfThem() {
        val values = BeanIntrospection.getIntrospection(TaggedHand::class.java).getProperty("x").orElseThrow().annotationMetadata
            .getAnnotationValuesByType(Header::class.java).map { it.stringValue("name").orElseThrow() }.sorted()
        assertEquals(listOf("X-1", "X-2"), values)
    }

    @Test
    fun aQueryAgainstAHandWrittenClassOfABoundInterfaceIsRejectedWhenAnonymous() {
        ApplicationContext.run(
            mapOf(
                "micronaut.graphql.tools.schema.locations" to "classpath:handwritten/schema.graphqls",
                "micronaut.graphql.tools.strict" to "false",
                "handwritten.enabled" to "true",
            ),
        ).use { context ->
            val graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            for (field in listOf("openStage", "openPhase")) {
                val result = graphQL.execute("{ $field { level } }")
                assertEquals(listOf("UNAUTHENTICATED"), result.errors.map { it.extensions?.get("code") }, field)
            }
        }
    }

    // The workaround: the property of the hand-written class carries its own guard.
    @Test
    fun aHandWrittenClassOfAPlainInterfaceGuardsThePropertyItDeclaresItself() {
        assertEquals(listOf("ADMIN"), roles(HandPhased::class.java, "level"))
    }

    @Test
    fun aQueryAgainstAHandWrittenClassWithItsOwnGuardIsRejectedWhenAnonymous() {
        ApplicationContext.run(
            mapOf(
                "micronaut.graphql.tools.schema.locations" to "classpath:handwrittenplain/schema.graphqls",
                "micronaut.graphql.tools.strict" to "false",
                "handwritten.plain.enabled" to "true",
            ),
        ).use { context ->
            val graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            val result = graphQL.execute("{ handPhased { level } }")
            assertEquals(listOf("UNAUTHENTICATED"), result.errors.map { it.extensions?.get("code") })
        }
    }

    // The caller is authenticated through the same context entry the security module reads for a request.
    private fun handPhasedLevel(roles: List<String>): Pair<Any?, List<Any?>> {
        ApplicationContext.run(
            mapOf(
                "micronaut.graphql.tools.schema.locations" to "classpath:handwrittenplain/schema.graphqls",
                "micronaut.graphql.tools.strict" to "false",
                "handwritten.plain.enabled" to "true",
            ),
        ).use { context ->
            val graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema::class.java)).build()
            val input = ExecutionInput.newExecutionInput("{ handPhased { level } }")
                .graphQLContext(mapOf(GraphQLSecurity.AUTHENTICATION_KEY to Authentication.build("user", roles)))
                .build()
            val result = graphQL.execute(input)
            val data = result.getData<Map<String, Map<String, Any?>>>()
            return data?.get("handPhased")?.get("level") to result.errors.map { it.extensions?.get("code") }
        }
    }

    @Test
    fun aQueryAgainstAHandWrittenClassWithItsOwnGuardIsForbiddenForACallerWithoutTheRole() {
        val (level, codes) = handPhasedLevel(listOf("USER"))
        assertNull(level)
        assertEquals(listOf("FORBIDDEN"), codes)
    }

    @Test
    fun aQueryAgainstAHandWrittenClassWithItsOwnGuardIsServedToACallerWithTheRole() {
        val (level, codes) = handPhasedLevel(listOf("ADMIN"))
        assertEquals(3, level)
        assertEquals(emptyList<Any?>(), codes)
    }
}
