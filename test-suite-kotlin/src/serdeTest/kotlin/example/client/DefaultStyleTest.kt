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

import example.codegen.current.model.RecentBooks
import example.codegen.current.model.RecentBooksVariables
import example.codegen.current.model.SignUp
import example.codegen.current.model.SignUpInput
import example.codegen.current.model.SignUpSignUpErrorValidationError
import example.codegen.current.model.SignUpVariables
import example.codegen.current.model.ValidationErrorCode
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/**
 * The calls of the migration guide in the default client style: the "before" of the same test in the style APOLLO_LEGACY.
 */
@MicronautTest
class DefaultStyleTest(@GraphQLClient("/") private val http: GraphQLHttpClient) {

    @Test
    fun aMutationTakesAnInputRecordAndTheUnionMemberIsARecord() {
        // tag::sign-up[]
        val response = http.executeBlocking(SignUp(SignUpVariables(SignUpInput("test", "secret", "Test", "User"))))

        val payload = response.requireData()
        val error = assertInstanceOf(SignUpSignUpErrorValidationError::class.java, payload.error)
        assertEquals(ValidationErrorCode.DUPLICATE, error.validationCode)
        assertEquals("User with username test already exists.", error.message)
        assertEquals("ValidationError", error.__typename)
        // end::sign-up[]
    }

    @Test
    fun aVariableThatMayBeLeftOutIsAnInputValue() {
        // tag::presence[]
        val byDefault = http.executeBlocking(RecentBooks(RecentBooksVariables(InputValue.omitted()))).requireData()
        val unlimited = http.executeBlocking(RecentBooks(RecentBooksVariables(InputValue.nullValue()))).requireData()
        val two = http.executeBlocking(RecentBooks(RecentBooksVariables(InputValue.of(2)))).requireData()

        assertEquals(3, byDefault.size)
        assertEquals(5, unlimited.size)
        assertEquals(2, two.size)
        // end::presence[]
    }
}
