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
package example.eager

import example.support.bindingFailure
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EagerBindingTest {

    private val port = mapOf<String, Any>("micronaut.server.port" to -1)

    @Test
    fun `a valid schema starts the server with the schema already bound`() {
        ApplicationContext.run(EmbeddedServer::class.java, port).use { server ->
            assertNotNull(
                server.applicationContext.getBean(GraphQLSchema::class.java).queryType.getFieldDefinition("allBooks")
            )
        }
    }

    @Test
    fun `a broken binding fails the server start`() {
        val e = assertThrows(BeanInstantiationException::class.java) {
            ApplicationContext.run(EmbeddedServer::class.java, port, BROKEN_BINDING)
        }

        val message = e.bindingFailure().message.orEmpty()
        assertTrue(message.contains("Query.unbound"), message)
    }

    @Test
    fun `a wrapped list return cannot bind to one abstract value`() {
        val e = assertThrows(BeanInstantiationException::class.java) {
            ApplicationContext.run(EmbeddedServer::class.java, contractPort("list-mismatch"),
                ReturnTypeContractFactory.ENVIRONMENT)
        }

        assertReturnTypeMismatch(e, "Query.listMismatch", "listMismatch")
    }

    @Test
    fun `a wrapped scalar return cannot bind to another built in scalar`() {
        val e = assertThrows(BeanInstantiationException::class.java) {
            ApplicationContext.run(EmbeddedServer::class.java, contractPort("scalar-mismatch"),
                ReturnTypeContractFactory.ENVIRONMENT)
        }

        assertReturnTypeMismatch(e, "Query.scalarMismatch", "scalarMismatch")
    }

    @Test
    fun `a wrapped built in scalar return binds to its matching schema type`() {
        ApplicationContext.run(EmbeddedServer::class.java, contractPort("scalar-match"),
            ReturnTypeContractFactory.ENVIRONMENT).use { server ->
            assertNotNull(server.applicationContext.getBean(GraphQLSchema::class.java).queryType
                .getFieldDefinition("scalarMatch"))
        }
    }

    @Test
    fun `with eager init off the broken server starts and the binding fails on first use`() {
        val lazy = mapOf<String, Any>("micronaut.server.port" to -1, "micronaut.graphql.tools.eager-init" to false)
        ApplicationContext.run(EmbeddedServer::class.java, lazy, BROKEN_BINDING).use { server ->
            assertThrows(BeanInstantiationException::class.java) {
                server.applicationContext.getBean(GraphQLSchema::class.java)
            }
        }
    }

    private fun contractPort(testCase: String): Map<String, Any> = port +
        (ReturnTypeContractFactory.CASE_PROPERTY to testCase)

    private fun assertReturnTypeMismatch(exception: BeanInstantiationException, coordinate: String, method: String) {
        val failure = exception.bindingFailure()
        assertEquals(BindingCode.INCORRECT_CLASS_MAPPING, failure.code)
        assertEquals(coordinate, failure.coordinate)
        assertTrue(failure.message.orEmpty().contains("GraphQL coordinate: $coordinate"), failure.message)
        assertTrue(failure.message.orEmpty().contains("Mapped method: "), failure.message)
        assertTrue(failure.message.orEmpty().contains("Mapped method: $method()"), failure.message)
    }

}
