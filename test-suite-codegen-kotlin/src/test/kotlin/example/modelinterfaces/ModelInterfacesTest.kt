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
package example.modelinterfaces

import example.modelinterfaces.model.Item
import example.modelinterfaces.model.ItemInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.Serializable

// The option modelInterfaces adds a JDK interface and an interface of this module to every generated model and input type.
class ModelInterfacesTest {

    @Suppress("UNCHECKED_CAST")
    private fun <T> roundTrip(value: T): T {
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(value) }
        return ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() as T }
    }

    @Test
    fun aModelImplementsTheListedInterfacesAndRoundTripsThroughJavaSerialization() {
        val item = Item("1", "first", listOf("a", "b"))

        assertInstanceOf(Serializable::class.java, item)
        assertInstanceOf(ModelMarker::class.java, item)
        assertEquals(item, roundTrip(item))
    }

    @Test
    fun anInputTypeImplementsTheListedInterfacesAndRoundTripsThroughJavaSerialization() {
        val input = ItemInput("first", listOf("a"))

        assertInstanceOf(Serializable::class.java, input)
        assertInstanceOf(ModelMarker::class.java, input)
        assertEquals(input, roundTrip(input))
    }
}
