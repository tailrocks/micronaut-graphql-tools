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

import example.guarded.model.ConstrainedInput
import io.micronaut.context.ApplicationContext
import jakarta.validation.Validator
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// A constraint annotation that a directive maps is written with the get: target, so Micronaut Validation reads it from the property of
// the generated data class input.
class GeneratedInputValidationTest {

    private val validator: Validator = context.getBean(Validator::class.java)

    private fun violated(input: ConstrainedInput): Set<String> =
        validator.validate(input).map { it.propertyPath.toString() }.toSet()

    @Test
    fun aValidInputHasNoViolation() {
        assertTrue(violated(ConstrainedInput(name = "a", code = "ab")).isEmpty())
    }

    @Test
    fun theMappedNotBlankConstraintTakesEffect() {
        assertEquals(setOf("name"), violated(ConstrainedInput(name = " ", code = "ab")))
    }

    @Test
    fun theMappedSizeConstraintTakesEffect() {
        assertEquals(setOf("code"), violated(ConstrainedInput(name = "a", code = "abcd")))
    }

    companion object {
        private val context: ApplicationContext = ApplicationContext.run()

        @JvmStatic
        @AfterAll
        fun close() = context.close()
    }
}
