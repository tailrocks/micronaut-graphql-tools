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

import example.guarded.model.Both
import example.guarded.model.Deep
import example.guarded.model.Direct
import example.guarded.model.GateLeaf
import example.guarded.model.Impl
import example.guarded.model.Member
import example.guarded.model.OpenPhase
import example.guarded.model.OpenStage
import example.guarded.model.Phase
import example.guarded.model.Placed
import example.guarded.model.ProbeInput
import example.guarded.model.Stage
import example.guarded.model.Twice
import example.guardedplain.model.TaggedLeaf
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.http.annotation.Header
import io.micronaut.security.annotation.Secured
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// A mapped directive annotation of an interface field reaches the property of every implementing class, because the introspection of
// the property does not inherit the annotations of the interface getter.
class GuardedInheritanceTest {

    private fun roles(type: Class<*>, property: String): List<String> =
        BeanIntrospection.getIntrospection(type).getProperty(property).orElseThrow().annotationMetadata
            .stringValues(Secured::class.java).toList()

    @Test
    fun aDirectlyGuardedFieldIsSecured() {
        assertEquals(listOf("ADMIN"), roles(Direct::class.java, "token"))
    }

    @Test
    fun anUnguardedFieldIsNotSecured() {
        assertEquals(emptyList<String>(), roles(Direct::class.java, "plain"))
        assertEquals(emptyList<String>(), roles(Impl::class.java, "plain"))
    }

    @Test
    fun anInterfaceGuardReachesTheImplementingProperty() {
        assertEquals(listOf("ADMIN"), roles(Impl::class.java, "token"))
    }

    @Test
    fun theGuardsOfTwoInterfacesReachTheirOwnProperties() {
        assertEquals(listOf("ADMIN"), roles(Both::class.java, "token"))
        assertEquals(listOf("AUDITOR"), roles(Both::class.java, "note"))
    }

    @Test
    fun aGuardOnBothTheInterfaceAndTheTypeIsNotDuplicated() {
        assertEquals(listOf("ADMIN"), roles(Twice::class.java, "token"))
    }

    // #1236: a guard added to an inherited property, by the implementing type or by a re-declaring interface, still introspects.
    @Test
    fun aGuardAddedByTheImplementingTypeToAnInheritedPropertyIntrospects() {
        val introspection = BeanIntrospection.getIntrospection(Stage::class.java)
        assertEquals(1, introspection.beanProperties.count { it.name == "level" })
        assertEquals(listOf("ADMIN"), roles(Stage::class.java, "level"))
    }

    // An object type that interfaceTypes generates as an interface is bound itself, so its own property carries the guard.
    @Test
    fun aGuardOnABoundInterfaceTypeIntrospectsOnceAndIsKept() {
        for (type in listOf(OpenStage::class.java, OpenPhase::class.java)) {
            val introspection = BeanIntrospection.getIntrospection(type)
            assertEquals(1, introspection.beanProperties.count { it.name == "level" })
            assertEquals(listOf("ADMIN"), roles(type, "level"))
        }
    }

    @Test
    fun aGuardAddedByAnInterfaceRedeclarationIntrospects() {
        val introspection = BeanIntrospection.getIntrospection(Phase::class.java)
        assertEquals(1, introspection.beanProperties.count { it.name == "level" })
        assertEquals(listOf("ADMIN"), roles(Phase::class.java, "level"))
    }

    @Test
    fun aGuardTwoLevelsUpReaches() {
        assertEquals(listOf("ADMIN"), roles(Deep::class.java, "secret"))
    }

    @Test
    fun aMethodOnlyAnnotationCompilesOnADataClassInputAndOnAUnionMember() {
        assertEquals(listOf("ADMIN"), roles(ProbeInput::class.java, "secret"))
        assertEquals(emptyList<String>(), roles(ProbeInput::class.java, "open"))
        assertEquals(listOf("ADMIN"), roles(Member::class.java, "secret"))
    }

    @Test
    fun aDocumentedRedeclarationInAnInterfaceChainStillIntrospects() {
        val introspection = BeanIntrospection.getIntrospection(Placed::class.java)
        assertEquals(1, introspection.beanProperties.count { it.name == "rank" })
        assertEquals(7, introspection.getProperty("rank").orElseThrow().get(Placed(7)))
    }

    // The sealed interface in between does not repeat its property, so the generated implementing property carries the nearest guard.
    @Test
    fun theNearestGuardOfASealedInterfaceChainReachesTheImplementingProperty() {
        assertEquals(listOf("AUDITOR"), roles(GateLeaf::class.java, "x"))
    }

    // A property that is missing from the metadata of a bound interface is a missing guard, so the interface keeps it although an
    // interface above it declares it with the same type.
    @Test
    fun aBoundInterfaceKeepsItsGuardedProperty() {
        for (type in listOf(OpenStage::class.java, OpenPhase::class.java)) {
            assertTrue(type.declaredMethods.any { it.name == "getLevel" }, "${type.simpleName} must declare level itself")
            assertEquals(listOf("ADMIN"), roles(type, "level"))
        }
    }

    // Every value of a repeatable annotation of the interface is enforced on the implementing property.
    @Test
    fun everyValueOfARepeatableAnnotationOfAnInterfaceReachesTheImplementingProperty() {
        val values = BeanIntrospection.getIntrospection(TaggedLeaf::class.java).getProperty("x").orElseThrow().annotationMetadata
            .getAnnotationValuesByType(Header::class.java).map { it.stringValue("name").orElseThrow() }.sorted()
        assertEquals(listOf("X-1", "X-2"), values)
    }
}
