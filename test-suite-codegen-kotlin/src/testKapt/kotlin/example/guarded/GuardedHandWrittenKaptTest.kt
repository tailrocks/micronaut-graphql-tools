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

import example.guarded.model.Entity2
import example.guarded.model.GateHand
import example.guardedplain.model.PA
import example.guardedplain.model.PB
import example.guardedplain.model.PC
import example.guardedplain.model.PD
import example.guardedplain.model.PE
import example.guardedplain.model.PF
import example.guardedplain.model.PH
import example.guardedplain.model.Phased
import example.guardedplain.model.Tagged
import example.guardedplain.model.TaggedMid
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.http.annotation.Header
import io.micronaut.security.annotation.Secured
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// A hand-written class of an interface that is not sealed, or of an object type written as an interface above a sealed one, inherits the
// guard of the interface property under kapt. The generator keeps the guarded re-declaration on that interface for it.
@Introspected
class PhasedImpl(override val level: Int?) : Phased

@Introspected
class Entity2Impl(override val level: Int?) : Entity2

@Introspected
class TaggedHand(override val x: Int?) : TaggedMid

@Introspected
class HandPA(override val x: Int?) : PA

@Introspected
class HandPB(override val x: Int?) : PB

@Introspected
class HandPC(override val x: Int?) : PC

@Introspected
class HandPD(override val x: Int?) : PD

@Introspected
class HandPE(override val x: Int?) : PE

@Introspected
class HandPF(override val x: Int?) : PF

@Introspected
class HandPH(override val x: Int?) : PH

class GuardedHandWrittenKaptTest {

    private fun roles(type: Class<*>, property: String): List<String> =
        BeanIntrospection.getIntrospection(type).getProperty(property).orElseThrow().annotationMetadata
            .stringValues(Secured::class.java).toList()

    @Test
    fun aHandWrittenClassOfAPlainInterfaceKeepsTheGuard() {
        assertEquals(listOf("ADMIN"), roles(PhasedImpl::class.java, "level"))
    }

    @Test
    fun aHandWrittenClassOfAnObjectTypeWrittenAsAnInterfaceKeepsTheGuardOfASealedParent() {
        assertEquals(listOf("ADMIN"), roles(Entity2Impl::class.java, "level"))
    }

    // A hand-written class implements these interfaces, and the guard that reaches it is the one of the nearest interface property that
    // is written above it: a plain interface that only carries what an interface above it writes is not repeated.
    @Test
    fun aHandWrittenClassOfAnInterfaceChainGetsTheNearestWrittenGuard() {
        assertEquals(listOf("ADMIN"), roles(HandPA::class.java, "x"))
        assertEquals(listOf("ADMIN"), roles(HandPB::class.java, "x"))
        assertEquals(listOf("ADMIN"), roles(HandPC::class.java, "x"))
        assertEquals(listOf("AUDITOR"), roles(HandPD::class.java, "x"))
        assertEquals(listOf("AUDITOR"), roles(HandPE::class.java, "x"))
        assertEquals(listOf("AUDITOR"), roles(HandPF::class.java, "x"))
        assertEquals(listOf("ADMIN"), roles(HandPH::class.java, "x"))
    }

    @Test
    fun aHandWrittenClassOfAnInterfaceWithRepeatedValuesKeepsAllOfThem() {
        val values = BeanIntrospection.getIntrospection(TaggedHand::class.java).getProperty("x").orElseThrow().annotationMetadata
            .getAnnotationValuesByType(Header::class.java).map { it.stringValue("name").orElseThrow() }.sorted()
        assertEquals(listOf("X-1", "X-2"), values)
    }

    // A generated sealed interface does not repeat the guard that differs from the one of the interface above it, so the class that
    // implements it by hand in the same package gets the guard of the interface above, not the one that the sealed interface declares.
    @Test
    fun aHandWrittenClassOfASealedInterfaceGetsTheGuardWrittenAbove() {
        assertEquals(listOf("ADMIN"), roles(GateHand::class.java, "x"))
    }
}
