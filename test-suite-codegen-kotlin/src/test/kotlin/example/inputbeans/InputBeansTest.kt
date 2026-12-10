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
import io.micronaut.graphql.tools.input.ArgumentValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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

        contact.address!!.street = "Side"
        contact.address!!.city = ArgumentValue.ofNullable("Paris")

        assertEquals("Side", contact.address!!.street)
        assertEquals("Paris", contact.address!!.city.value)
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
