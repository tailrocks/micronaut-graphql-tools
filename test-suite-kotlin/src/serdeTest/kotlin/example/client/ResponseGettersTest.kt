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
package example.client

import io.micronaut.graphql.tools.client.GraphQLError
import io.micronaut.graphql.tools.client.GraphQLResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.reflect.typeOf

/**
 * The response reads as properties: data and errors, with no errors as null.
 */
class ResponseGettersTest {

    @Test
    fun theGettersAreProperties() {
        val ok = GraphQLResponse("value", true, listOf(), mapOf(), null)
        assertEquals("value", ok.data)
        assertNull(ok.errors)
        assertEquals(0, ok.errors().size)

        val failed = GraphQLResponse<String>(null, true, listOf(GraphQLError("boom", listOf(), listOf(), mapOf())), mapOf(), null)
        assertNull(failed.data)
        assertEquals("boom", failed.errors!![0].message)
        assertEquals(failed.errors(), failed.errors)
    }

    @Test
    fun theCompilerAsksForANullCheckOfDataAndNotOfRequireData() {
        val response = GraphQLResponse<String>("value", true, listOf(), mapOf(), null)

        // the types that the compiler gives the two members: data() is String?, requireData() is String
        assertTrue(compileTimeType(response.data()).isMarkedNullable)
        assertFalse(compileTimeType(response.requireData()).isMarkedNullable)
        assertEquals(5, response.data()?.length)
        assertEquals(5, response.requireData().length)
    }

    private inline fun <reified T> compileTimeType(value: T) = typeOf<T>()
}
