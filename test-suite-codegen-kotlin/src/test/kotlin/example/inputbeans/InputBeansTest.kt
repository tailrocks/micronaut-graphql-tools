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
package example.inputbeans

import example.inputbeans.model.Address
import example.inputbeans.model.Contact
import example.inputbeans.model.ContactPatch
import example.inputbeans.model.Priority
import io.micronaut.core.beans.BeanIntrospection
import io.micronaut.core.beans.BeanProperty
import io.micronaut.graphql.tools.internal.input.InputObjectConverter
import io.micronaut.graphql.tools.internal.input.ValueConverter
import io.micronaut.graphql.tools.input.ArgumentValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The option inputStyle BEAN writes the guide inputs as data classes with var properties: the primary constructor, its defaults and the
// omission tracking are the ones of the default style, and the properties can be set.
class InputBeansTest {

    @Test
    fun aNullableFieldHasTheDefaultNullAndAPropertyCanBeSet() {
        val contact = Contact(name = "Ada", count = 1)

        assertNull(contact.nickname)
        contact.nickname = "A"
        contact.priority = Priority.HIGH
        contact.name = "Grace"

        assertEquals(Contact(name = "Grace", nickname = "A", priority = Priority.HIGH, count = 1), contact)
    }

    @Test
    fun aNestedInputIsMutableToo() {
        val contact = Contact(name = "Ada", count = 1, address = Address(street = "Main"))

        val address = checkNotNull(contact.address) { "the contact has no address" }
        address.street = "Side"
        address.city = ArgumentValue.ofNullable("Paris")

        assertEquals("Side", contact.address?.street)
        assertEquals("Paris", contact.address?.city?.value)
    }

    @Test
    fun anOmittedFieldAndAnExplicitNullStayApart() {
        val patch = ContactPatch(rank = 1)

        assertTrue(patch.name.isOmitted)
        patch.name = ArgumentValue.ofNullable(null)

        assertFalse(patch.name.isOmitted)
        assertNull(patch.name.value)
    }

    @Test
    fun theIntrospectionTakesThePrimaryConstructorSoTheLibraryNeverCallsASetter() {
        val introspection = BeanIntrospection.getIntrospection(Contact::class.java)

        assertEquals(listOf("name", "nickname", "age", "priority", "count", "tags", "address"),
            introspection.constructorArguments.map { it.name })
        assertEquals(Contact(name = "Ada", count = 2), introspection.instantiate("Ada", null, null, null, 2, null, null))
    }

    // The binder of the library converts the variables of a query to an input through the introspected primary constructor, because a Kotlin
    // data class bean has no @Creator: its constructor is the one that the introspection takes, and the properties are never set one by one.
    private fun <T : Any> converter(type: Class<T>, converters: Map<String, ValueConverter> = emptyMap(), argumentValues: Set<String> = emptySet()):
        InputObjectConverter {
        @Suppress("UNCHECKED_CAST")
        val introspection = BeanIntrospection.getIntrospection(type) as BeanIntrospection<Any>
        val builder = InputObjectConverter.builder(introspection)
        for (property in introspection.beanProperties) {
            @Suppress("UNCHECKED_CAST")
            builder.addField(property.name, property as BeanProperty<Any, Any>,
                converters[property.name] ?: ValueConverter { it }, property.name in argumentValues)
        }
        return builder.build()
    }

    @Test
    fun theVariablesOfAQueryBindThroughThePrimaryConstructor() {
        val address = converter(Address::class.java, argumentValues = setOf("city"))
        val contact = converter(Contact::class.java, mapOf(
            "priority" to ValueConverter { Priority.valueOf(it as String) },
            "address" to ValueConverter { address.convert(it) }))

        val bound = contact.convert(mapOf("name" to "Ada", "priority" to "HIGH", "count" to 3, "tags" to listOf("a", "b"),
            "address" to mapOf("street" to "Main", "city" to "Paris"))) as Contact

        assertEquals(Contact(name = "Ada", priority = Priority.HIGH, count = 3, tags = listOf("a", "b"),
            address = Address(street = "Main", city = ArgumentValue.ofNullable("Paris"))), bound)
        val defaults = contact.convert(mapOf("name" to "Grace", "count" to 1)) as Contact
        assertEquals(Contact(name = "Grace", count = 1), defaults)
        // the schema default LOW is applied by graphql-java before the converter, so an absent field stays null here
        assertNull(defaults.priority)
        assertNull((contact.convert(mapOf("name" to "Grace", "count" to 1, "priority" to null)) as Contact).priority)
        val same = Contact(name = "Ada", count = 1)
        assertSame(same, contact.convert(same))
    }

    @Test
    fun theEqualityIsByValue() {
        val one = Contact(name = "Ada", count = 1)
        val two = Contact(name = "Ada", count = 1)

        assertEquals(one, two)
        assertEquals(one.hashCode(), two.hashCode())
        two.count = 2
        assertNotEquals(one, two)
    }
}
