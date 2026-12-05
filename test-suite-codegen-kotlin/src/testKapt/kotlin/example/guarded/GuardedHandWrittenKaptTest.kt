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
import example.guardedplain.model.Phased
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.security.annotation.Secured
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// A hand-written class of an interface that is not sealed, or of an object type written as an interface above a sealed one, inherits the
// guard of the interface property under kapt. The generator keeps the guarded re-declaration on that interface for it.
@Introspected
class PhasedImpl(override val level: Int?) : Phased

@Introspected
class Entity2Impl(override val level: Int?) : Entity2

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
}
