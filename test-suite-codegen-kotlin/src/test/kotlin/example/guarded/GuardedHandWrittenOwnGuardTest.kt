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
package example.guarded

import example.guardedplain.model.PA
import example.guardedplain.model.PD
import example.guardedplain.model.Phased
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.security.annotation.Secured
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// The hand-written classes that declare their own guard, as the build and the startup require (hand-written-guard-not-declared): the
// guard is the one of the property of the class, under KSP and under kapt (this source set is compiled by both).
@Introspected
class OwnGuardPA(@get:Secured("ADMIN") override val x: Int?) : PA

@Introspected
class OwnGuardPhased(@get:Secured("ADMIN") override val level: Int?) : Phased

@Introspected
class OwnGuardPD(@get:Secured("AUDITOR") override val x: Int?) : PD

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
}
