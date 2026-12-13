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
package example.beanconstructor

import example.beanconstructor.model.Gift
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// modelStyle = BEAN with beanConstructor = ALL_ARGS writes a model that has both a no-argument constructor and one that takes every property in
// schema order; the generated Kotlin compiles with this module (#1406).
class BeanConstructorTest {

    @Test
    fun theAllArgsConstructorTakesEveryPropertyInSchemaOrder() {
        val gift = Gift("1", "Tea", "for you", 2)

        assertEquals("1", gift.id)
        assertEquals("Tea", gift.label)
        assertEquals("for you", gift.note)
        assertEquals(2, gift.quantity)
    }

    @Test
    fun theNoArgConstructorStillExistsAndThePropertiesCanBeSet() {
        val gift = Gift()
        assertNull(gift.note)

        gift.id = "1"
        gift.label = "Tea"
        gift.quantity = 2

        assertEquals(Gift("1", "Tea", null, 2), gift)
        assertEquals(Gift("1", "Tea", null, 2).hashCode(), gift.hashCode())
        assertNotEquals(Gift("1", "Tea", "x", 2), gift)
    }
}
