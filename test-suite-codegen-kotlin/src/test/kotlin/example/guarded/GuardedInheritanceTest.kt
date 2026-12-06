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

import example.guarded.model.Again
import example.guarded.model.Both
import example.guarded.model.Direct
import example.guarded.model.Entity
import example.guarded.model.Entity2
import example.guarded.model.GateHand
import example.guarded.model.GateLeaf
import example.guarded.model.Impl
import example.guarded.model.Member
import example.guarded.model.Opened
import example.guarded.model.Phase
import example.guarded.model.ProbeInput
import example.guarded.model.Stage
import example.guardedplain.model.TaggedLeaf
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.http.annotation.Header
import io.micronaut.security.annotation.Secured
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

// Hand-written classes of an object type that interfaceTypes writes as an interface.
@Introspected
class OpenedImpl(override val t: String?) : Opened

@Introspected
class AgainImpl(override val f: Int?) : Again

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
    fun aGuardRedeclaredOnAnImplementingTypeLoadsAndIsSecured() {
        assertEquals(listOf("ADMIN"), roles(Stage::class.java, "level"))
    }

    @Test
    fun aGuardRedeclaredOnAnInterfaceLoadsAndReachesTheImplementingProperty() {
        assertEquals(listOf("ADMIN"), roles(Phase::class.java, "level"))
    }

    // An object type that interfaceTypes writes as an interface is the type that the binding introspects, so its own property carries
    // the guard.
    @Test
    fun aGuardOfAnObjectTypeWrittenAsAnInterfaceStaysOnItsOwnProperty() {
        assertEquals(listOf("ADMIN"), roles(Entity::class.java, "id"))
    }

    @Test
    fun aGuardOfAParentInterfaceReachesAnObjectTypeWrittenAsAnInterface() {
        assertEquals(listOf("ADMIN"), roles(Entity2::class.java, "level"))
    }

    // The interface that carries the guard stays the only written declaration above a hand-written class, so the class loads.
    @Test
    fun aHandWrittenClassOfAnObjectTypeWrittenAsAnInterfaceLoads() {
        assertEquals(listOf("ADMIN"), roles(Opened::class.java, "t"))
        assertEquals(listOf("ADMIN"), roles(Again::class.java, "f"))
        assertEquals(true, BeanIntrospection.getIntrospection(OpenedImpl::class.java).getProperty("t").isPresent)
        assertEquals(true, BeanIntrospection.getIntrospection(AgainImpl::class.java).getProperty("f").isPresent)
    }

    @Test
    fun kaptLetsAHandWrittenClassInheritTheGuardOfTheInterface() {
        assumeTrue(System.getProperty("codegen.kotlin.processor") == "kapt")
        assertEquals(listOf("ADMIN"), roles(OpenedImpl::class.java, "t"))
        assertEquals(listOf("ADMIN"), roles(AgainImpl::class.java, "f"))
    }

    // The interface that stays plain keeps the re-declaration that carries the guard.
    @Test
    fun aPlainInterfaceKeepsItsGuard() {
        assertEquals(listOf("ADMIN"), roles(example.guardedplain.model.Phased::class.java, "level"))
    }

    // The sealed interface in between does not repeat its guard, so the implementing property is the only declaration that carries the
    // nearest one.
    @Test
    fun theNearestGuardOfASealedInterfaceChainReachesTheImplementingProperty() {
        assertEquals(listOf("AUDITOR"), roles(GateLeaf::class.java, "x"))
    }

    // Every value of a repeatable annotation of the interface reaches the implementing property, and the interface in between does not
    // repeat the property, so the introspection of the class loads.
    @Test
    fun aRepeatableAnnotationOfAnInterfaceReachesTheImplementingProperty() {
        val values = BeanIntrospection.getIntrospection(TaggedLeaf::class.java).getProperty("x").orElseThrow().annotationMetadata
            .getAnnotationValuesByType(Header::class.java).map { it.stringValue("name").orElseThrow() }.sorted()
        assertEquals(listOf("X-1", "X-2"), values)
    }

    // The class that a hand-written implementation of the sealed interface produces still loads: only the property of the interface
    // above the sealed one is a declaration above it.
    @Test
    fun aHandWrittenClassOfASealedInterfaceLoads() {
        assertEquals(true, BeanIntrospection.getIntrospection(GateHand::class.java).getProperty("x").isPresent)
    }

    @Test
    fun aMethodOnlyAnnotationCompilesOnADataClassInputAndOnAUnionMember() {
        assertEquals(listOf("ADMIN"), roles(ProbeInput::class.java, "secret"))
        assertEquals(emptyList<String>(), roles(ProbeInput::class.java, "open"))
        assertEquals(listOf("ADMIN"), roles(Member::class.java, "secret"))
    }
}
