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
package example.codegen

import example.codegen.current.GeneratedClient
import example.codegen.current.model.ProfileName
import example.codegen.current.model.RecentBooks
import example.codegen.current.model.RecentBooksVariables
import example.codegen.current.model.SearchProfileSearchProfile
import example.codegen.current.model.SecurityErrorCode
import example.codegen.current.model.SignIn
import example.codegen.current.model.SignInSignInErrorSecurityError
import example.codegen.current.model.SignInVariables
import example.codegen.current.model.SignUp
import example.codegen.current.model.SignUpInput
import example.codegen.current.model.SignUpVariables
import example.codegen.older.model.SignInSignInError
import example.codegen.older.model.SignInSignInErrorOther
import example.codegen.older.model.SignInSignInErrorValidationError
import example.codegen.older.model.ValidationErrorCode
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.OtherType
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@MicronautTest
class GeneratedModelsTest(
    private val client: GeneratedClient,
    @GraphQLClient("/") private val http: GraphQLHttpClient,
    private val mapper: ObjectMapper
) {

    @Test
    fun theGeneratedInterfaceReturnsTheGeneratedModels() {
        val profiles: List<SearchProfileSearchProfile> = client.searchProfile("bob", InputValue.omitted())

        assertEquals(listOf(SearchProfileSearchProfile("bob", "Bob Di")), profiles)
        val name: ProfileName = profiles[0]
        assertEquals("bob", name.username())
        assertEquals(5, client.allBooks().size)
        assertTrue(client.allBooks()[0].sellers.isNotEmpty())
        assertEquals(42L, client.echoLong(42L))
    }

    @Test
    fun anOmittedVariableAppliesTheDefaultAnExplicitNullDoesNotAndAValueIsSent() {
        assertEquals(3, client.recentBooks(InputValue.omitted()).size)
        assertEquals(5, client.recentBooks(InputValue.nullValue()).size)
        assertEquals(2, client.recentBooks(InputValue.of(2)).size)
        assertEquals("{}", mapper.writeValueAsString(RecentBooksVariables(InputValue.omitted())))
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksVariables(InputValue.nullValue())))
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksVariables(InputValue.of(2))))
    }

    @Test
    fun aGeneratedDescriptorRunsThroughTheClientWithoutTheInterface() {
        val operation = RecentBooks(RecentBooksVariables(InputValue.of(1)))

        assertEquals("RecentBooks", operation.name)
        assertEquals(OperationType.QUERY, operation.kind)
        assertEquals("recentBooks", operation.rootField)
        assertEquals(RecentBooks.DOCUMENT, operation.document)
        assertEquals(64, operation.hash.length)
        val response = http.executeBlocking(operation)
        assertEquals(1, response.dataOrThrow()!!.size)
        assertEquals(200, response.httpResponse()!!.code())
    }

    @Test
    fun aMutationInputIsAGeneratedRecord() {
        val payload = client.signUp(SignUpInput("codegen-kay", "secret", "Kay", "Quill"))

        assertNull(payload.error)
        assertEquals("codegen-kay", payload.data!!.username)
        val viaDescriptor = http.executeBlocking(SignUp(SignUpVariables(SignUpInput("codegen-kay", "secret", "Kay", "Quill"))))
        assertEquals("ValidationError", viaDescriptor.dataOrThrow()!!.error!!.__typename())
    }

    @Test
    fun aKnownUnionMemberAndEnumConstantAreTyped() {
        val payload = client.signIn("test", "wrong")

        val error = assertInstanceOf(SignInSignInErrorSecurityError::class.java, payload.error)
        assertEquals(SecurityErrorCode.INCORRECT_CREDENTIALS, error.securityCode)
        assertEquals("SecurityError", error.__typename)
        assertFalse(payload.error is OtherType)
        val viaDescriptor = http.executeBlocking(SignIn(SignInVariables("test", "test")))
        assertNull(viaDescriptor.dataOrThrow()!!.error)
        assertEquals("test", viaDescriptor.dataOrThrow()!!.data!!.username)
    }

    @Test
    fun anUnknownEnumValueOfARealResponseIsTheDefaultConstant() {
        val response = http.executeBlocking(
            example.codegen.older.model.SignUp(
                example.codegen.older.model.SignUpVariables(example.codegen.older.model.SignUpInput("test", "secret", "Test", "Test"))
            )
        )

        val error = assertInstanceOf(
            example.codegen.older.model.SignUpSignUpErrorValidationError::class.java, response.dataOrThrow()!!.error
        )
        assertEquals(ValidationErrorCode.UNKNOWN__, error.validationCode)
        assertTrue(error.message.isNotEmpty())
    }

    @Test
    fun anUnknownTypenameOfARealResponseIsTheOtherRecord() {
        val response = http.executeBlocking(
            example.codegen.older.model.SignIn(example.codegen.older.model.SignInVariables("test", "wrong"))
        )

        val error: SignInSignInError? = response.dataOrThrow()!!.error
        val other = assertInstanceOf(SignInSignInErrorOther::class.java, error)
        assertEquals("SecurityError", other.__typename)
    }

    @Test
    fun aTypeTheSelectionDoesNotNameMatchesTheOtherTypeMarker() {
        val response = http.executeBlocking(
            example.codegen.older.model.SignIn(example.codegen.older.model.SignInVariables("test", "wrong"))
        )

        // tag::other-type[]
        val described = when (val error: SignInSignInError? = response.dataOrThrow()!!.error) {
            is SignInSignInErrorValidationError -> "invalid: " + error.message
            is OtherType -> "other type: " + error.__typename()
            else -> "no error"
        }
        // end::other-type[]

        assertEquals("other type: SecurityError", described)
    }

}
