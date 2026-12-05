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
import example.guarded.model.Direct
import example.guarded.model.Entity
import example.guarded.model.Entity2
import example.guarded.model.Impl
import example.guarded.model.Phase
import example.guarded.model.Stage
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.security.annotation.Secured
import org.junit.jupiter.api.Assertions.assertEquals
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
}
