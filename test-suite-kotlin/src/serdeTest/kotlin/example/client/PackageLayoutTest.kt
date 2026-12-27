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

import example.layout.LayoutAllBooksQuery
import example.layout.fragment.LayoutBookParts
import example.layout.mutation.LayoutSignUpMutation
import example.layout.query.LayoutBooksQuery
import example.layout.type.SignUpInput
import example.layout.type.ValidationErrorCode
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test

/**
 * A client of the style APOLLO_LEGACY with the package layout `SPLIT` and `SOURCE` (#1002), called from Kotlin: the request classes are
 * in the packages of the directories of their documents, the inputs and enums in `type` and the fragments in `fragment`.
 */
@MicronautTest
class PackageLayoutTest(@GraphQLClient("/") private val http: GraphQLHttpClient) {

    @Test
    fun aQueryWithAFragmentIsReadFromThePackagesOfTheLayout() {
        // tag::query[]
        val book = http.executeBlocking(LayoutBooksQuery.builder().build()).requireData().recentBooks[0]

        val parts: LayoutBookParts = book.fragments.layoutBookParts
        assertEquals(book.title, parts.title())
        assertEquals(book.year, parts.year)
        // end::query[]
    }

    @Test
    fun aMutationWithAnInputAndAnEnumIsCalledFromThePackagesOfTheLayout() {
        // tag::mutation[]
        val data = http.executeBlocking(
            LayoutSignUpMutation.builder()
                .input(SignUpInput.builder().username("test").password("secret").firstName("Test").lastName("User").build())
                .build()
        ).requireData()

        val error = assertInstanceOf(LayoutSignUpMutation.AsValidationError::class.java, data.signUp.error)
        assertEquals(ValidationErrorCode.DUPLICATE, error.validationCode)
        // end::mutation[]
    }

    @Test
    fun aDocumentAtTheRootOfTheOperationDirectoryStaysInTheModelPackage() {
        assertFalse(http.executeBlocking(LayoutAllBooksQuery.builder().build()).requireData().allBooks.isEmpty())
    }
}
