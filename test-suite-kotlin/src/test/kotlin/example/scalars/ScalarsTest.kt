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
package example.scalars

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.scalars.ScalarConfiguration
import io.micronaut.graphql.tools.scalars.ScalarsConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

// Runs on the JVM and as a native binary (nativeTest): the standard scalars of the scalars module, from the schema to the
// JSON of the response.
class ScalarsTest : ScalarHandlingSpec() {

    @Test
    fun anUnknownScalarIdFailsTheStartup() {
        val properties = mapOf("micronaut.graphql.tools.scalars.local-dat.enabled" to false)
        val failure = assertThrows(Exception::class.java) {
            ApplicationContext.run(properties, SCALARS_DEFAULTS).close()
        }
        val messages = generateSequence<Throwable>(failure) { it.cause }.joinToString("\n") { it.message ?: "" }
        assertTrue(messages.contains("micronaut.graphql.tools.scalars.local-dat"), failure.toString())
        assertTrue(messages.contains("local-date"), failure.toString())
    }

    @Test
    fun aMisspelledPropertyOfAKnownScalarFailsTheStartup() {
        val properties = mapOf("micronaut.graphql.tools.scalars.local-date.nmae" to "Date")
        val failure = assertThrows(Exception::class.java) {
            ApplicationContext.run(properties, SCALARS_DEFAULTS).close()
        }
        val messages = generateSequence<Throwable>(failure) { it.cause }.joinToString("\n") { it.message ?: "" }
        assertTrue(messages.contains("micronaut.graphql.tools.scalars.local-date.nmae"), failure.toString())
        assertTrue(messages.contains("enabled, name, format"), failure.toString())
    }

    @Test
    fun anInvalidValueIsAnErrorThatNamesTheScalar() {
        ApplicationContext.run(emptyMap<String, Any>(), SCALARS_DEFAULTS).use { context ->
            val result = execute(context, "{ bookedOn(date: \"next week\") }")
            assertFalse(result.errors.isEmpty())
            assertTrue(result.errors[0].message.contains("LocalDate"), result.errors.toString())

            val variable = execute(context, "query (\$d: Duration!) { elapsed(spent: \$d) }", mapOf("d" to "90 minutes"))
            assertFalse(variable.errors.isEmpty())
            assertTrue(variable.errors[0].message.contains("Duration"), variable.errors.toString())
        }
    }

    @Test
    fun aJsonNumberThatCannotBeWrittenIsAnErrorThatNamesTheScalar() {
        ApplicationContext.run(emptyMap<String, Any>(), SCALARS_DEFAULTS).use { context ->
            val values = listOf<Any>(
                mapOf("a" to Double.NaN),
                mapOf("a" to listOf(java.math.BigDecimal("1e-10000"))),
                listOf(java.math.BigDecimal("1e10000")),
            )
            for (value in values) {
                val result = execute(context, "query (\$j: JSON) { payload(data: \$j) }", mapOf("j" to value))
                assertFalse(result.errors.isEmpty(), value.toString())
                assertTrue(result.errors[0].message.contains("JSON"), result.errors.toString())
            }
            val literal = execute(context, "{ payload(data: {a: 1e10000}) }")
            assertFalse(literal.errors.isEmpty())
            assertTrue(literal.errors[0].message.contains("JSON"), literal.errors.toString())
        }
    }

    @Test
    fun theConfigurationOfAScalarHasPropertiesThatCanBeSetAndCleared() {
        val scalar = ScalarConfiguration("local-date")
        scalar.format = "uuuu/MM/dd"
        assertEquals("uuuu/MM/dd", scalar.format)
        scalar.format = null
        assertNull(scalar.format)

        val scalars = ScalarsConfiguration()
        scalars.zone = ZoneOffset.UTC
        assertEquals(ZoneOffset.UTC, scalars.zone)
        scalars.zone = null
        assertNull(scalars.zone)
    }
}
