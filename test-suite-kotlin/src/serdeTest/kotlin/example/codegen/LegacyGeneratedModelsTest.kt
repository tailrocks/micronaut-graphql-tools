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

import example.codegen.legacy.LegacyClient
import example.codegen.legacy.model.BookBasics
import example.codegen.legacy.model.BookCard
import example.codegen.legacy.model.BookFormat
import example.codegen.legacy.model.BookFormatInput
import example.codegen.legacy.model.BookWithSellers
import example.codegen.legacy.model.EchoFormatQuery
import example.codegen.legacy.model.FormatFields
import example.codegen.legacy.model.FragmentBooksQuery
import example.codegen.legacy.model.FragmentClassBooksQuery
import example.codegen.legacy.model.FragmentClassCardsQuery
import example.codegen.legacy.model.FragmentClassRecentQuery
import example.codegen.legacy.model.FragmentClassSignInMutation
import example.codegen.legacy.model.FragmentOneBookQuery
import example.codegen.legacy.model.FragmentSignInMutation
import example.codegen.legacy.model.PartialQuery
import example.codegen.legacy.model.SecurityErrorCode
import example.codegen.legacy.model.SignInMutation
import example.codegen.legacy.model.SignInResult
import example.codegen.legacyolder.model.SignUpMutation
import example.codegen.legacyolder.model.ValidationErrorCode
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The generated client in the style APOLLO_LEGACY against the embedded server, read from Kotlin: the accessors are properties, a union member
 * is tested with `is` and an exhaustive `when` over the sealed interface needs no `else`.
 */
@MicronautTest
class LegacyGeneratedModelsTest(
    private val client: LegacyClient,
    @GraphQLClient("/") private val http: GraphQLHttpClient
) {

    @Test
    fun lowercaseSchemaNamesWorkWithCapitalizedModelTypes() {
        val input = BookFormatInput.builder().format("DIGITAL").build()
        val data = http.executeBlocking(EchoFormatQuery.builder().input(input).build()).dataOrThrow()!!

        val fragment: FormatFields = data.fragments.formatFields
        assertEquals(BookFormat.DIGITAL, data.echoBookFormat)
        assertEquals(BookFormat.DIGITAL, fragment.echoBookFormat)
    }

    @Test
    fun aUnionMemberIsTestedWithIsAndItsEnumHasTheRawValue() {
        val data: SignInMutation.Data = client.signIn("test", "wrong")

        val error = data.signIn.error
        assertTrue(error is SignInMutation.AsSecurityError)
        error as SignInMutation.AsSecurityError
        assertEquals(SecurityErrorCode.INCORRECT_CREDENTIALS, error.securityCode)
        assertEquals("INCORRECT_CREDENTIALS", error.securityCode.rawValue())
        assertEquals("SecurityError", error.__typename)
        assertNull(data.signIn.data)
        assertEquals("SignInPayload", data.signIn.__typename)
        assertEquals("Mutation", data.__typename)
    }

    @Test
    fun anExhaustiveWhenOverTheSealedInterfaceNeedsNoElse() {
        val error: SignInMutation.Error = client.signIn("test", "wrong").signIn.error!!

        val description = when (error) {
            is SignInMutation.AsValidationError -> "validation " + error.validationCode.rawValue()
            is SignInMutation.AsSecurityError -> "security " + error.securityCode.rawValue()
            is SignInMutation.AsError -> "other " + error.__typename
        }

        assertEquals("security INCORRECT_CREDENTIALS", description)
    }

    @Test
    fun anUnknownEnumValueOfARealReplyIsTheUnknownConstantAndSafeValueOfReadsTheRawValue() {
        val response = http.executeBlocking(
            SignUpMutation(SignUpMutation.Variables(example.codegen.legacyolder.model.SignUpInput("test", "secret", "Test", "Test")))
        )

        val error = assertInstanceOf(SignUpMutation.AsValidationError::class.java, response.dataOrThrow()!!.signUp.error)
        assertEquals(ValidationErrorCode.`$UNKNOWN`, error.validationCode)
        assertEquals("\$UNKNOWN", error.validationCode.rawValue())
        assertEquals(ValidationErrorCode.NOT_FOUND, ValidationErrorCode.safeValueOf("NOT_FOUND"))
        assertEquals("NOT_FOUND", ValidationErrorCode.NOT_FOUND.rawValue())
        assertEquals(ValidationErrorCode.`$UNKNOWN`, ValidationErrorCode.safeValueOf("DUPLICATE"))
    }

    @Test
    fun anUnknownTypenameOfARealReplyIsTheRecordOfTheUnion() {
        val response = http.executeBlocking(
            example.codegen.legacyolder.model.SignInMutation(example.codegen.legacyolder.model.SignInMutation.Variables("test", "wrong"))
        )

        val error = assertInstanceOf(example.codegen.legacyolder.model.SignInMutation.AsError::class.java, response.dataOrThrow()!!.signIn.error)
        assertEquals("SecurityError", error.__typename)
    }

    @Test
    fun aRecordWithOneFragmentReadsItFromTheSameObjectAndKeepsThePlainAccessors() {
        val data = http.executeBlocking(FragmentOneBookQuery(FragmentOneBookQuery.Variables())).dataOrThrow()!!

        val book = data.recentBooks[0]
        assertEquals(book.title, book.fragments.bookBasics.title)
        assertEquals(book.id, book.fragments.bookBasics.id)
        assertEquals(book.year, book.fragments.bookBasics.year)
        assertTrue(book.title.isNotEmpty())
    }

    @Test
    fun aRecordWithTwoFragmentsHasOneAccessorForEachAndASharedFragmentIsOneType() {
        val data = http.executeBlocking(FragmentBooksQuery(FragmentBooksQuery.Variables())).dataOrThrow()!!

        val first = data.allBooks[0]
        assertEquals(first.title, first.fragments.bookBasics.title)
        assertEquals(first.sellers.size, first.fragments.bookSellers.sellers.size)
        assertEquals(first.sellers[0].name, first.fragments.bookSellers.sellers[0].name)
        assertEquals(2, data.recentBooks.size)
        val shared: BookBasics = data.recentBooks[0].fragments.bookBasics
        assertEquals(first.fragments.bookBasics.javaClass, shared.javaClass)
        assertEquals(BookBasics::class.java, shared.javaClass)
        assertEquals(data.recentBooks[0].title, shared.title)
    }

    private fun describe(seller: BookWithSellers.Seller): String = "${seller.name}:${seller.price}"

    @Test
    fun twoOperationsThatSpreadOneFragmentReturnOneClassAndOneHelperTakesTheValueOfBoth() {
        val books = http.executeBlocking(FragmentClassBooksQuery(FragmentClassBooksQuery.Variables())).dataOrThrow()!!
        val recent = http.executeBlocking(FragmentClassRecentQuery(FragmentClassRecentQuery.Variables())).dataOrThrow()!!

        val one = books.allBooks[0]
        val two = recent.recentBooks[0]
        assertEquals(BookWithSellers::class.java, one.fragments.bookWithSellers.javaClass)
        assertEquals(BookWithSellers::class.java, two.fragments.bookWithSellers.javaClass)
        val fromOne: BookWithSellers.Seller = one.sellers[0]
        val fromTwo: BookWithSellers.Seller = two.sellers[0]
        assertEquals(describe(fromOne), describe(one.fragments.bookWithSellers.sellers[0]))
        assertEquals(describe(fromTwo), describe(two.fragments.bookWithSellers.sellers[0]))
        assertEquals(one.title, one.fragments.bookWithSellers.title)
        assertTrue(two.label.isNotEmpty())
    }

    @Test
    fun aFragmentSpreadInsideAFragmentAndInsideAListIsReadFromTheSameObject() {
        val book = http.executeBlocking(FragmentClassCardsQuery(FragmentClassCardsQuery.Variables())).dataOrThrow()!!.recentBooks[0]

        val card: BookCard = book.fragments.bookCard
        assertEquals(book.year, card.year)
        val inner: BookWithSellers = card.fragments.bookWithSellers
        assertEquals(book.title, inner.title)
        val seller = inner.sellers[0]
        assertEquals(seller.name, seller.fragments.sellerParts.name)
        assertEquals(seller.price, seller.fragments.sellerParts.price)
        assertEquals(book.sellers[0].fragments.sellerParts, seller.fragments.sellerParts)
    }

    @Test
    fun aFragmentSpreadInsideAnAbstractSelectionOfAFragmentIsReadByTheMember() {
        val data = http.executeBlocking(FragmentClassSignInMutation(FragmentClassSignInMutation.Variables("test", "wrong"))).dataOrThrow()!!

        val result: SignInResult = data.signIn.fragments.signInResult
        val error = assertInstanceOf(SignInResult.AsSecurityError::class.java, result.error)
        assertEquals(error.message, error.fragments.securityBits.message)
        assertEquals("INCORRECT_CREDENTIALS", error.fragments.securityBits.securityCode.rawValue())
        assertEquals(SignInResult.AsSecurityError::class.java, data.signIn.error!!.javaClass)
    }

    @Test
    fun aFragmentOnAUnionMemberIsHeldByTheRecordOfTheMember() {
        val data = http.executeBlocking(FragmentSignInMutation(FragmentSignInMutation.Variables("test", "wrong"))).dataOrThrow()!!

        val error = assertInstanceOf(FragmentSignInMutation.AsSecurityError::class.java, data.signIn.error)
        assertEquals(error.message, error.fragments.securityBits.message)
        assertEquals(error.securityCode, error.fragments.securityBits.securityCode)
        assertEquals("INCORRECT_CREDENTIALS", error.fragments.securityBits.securityCode.rawValue())
    }

    @Test
    fun partialDataHasNullComponentsAndTheErrorsList() {
        val response = http.executeBlocking(PartialQuery(PartialQuery.Variables()))

        assertEquals("unreliable", response.errors()[0].path()[0])
        assertNull(response.requireData().unreliable)
        assertTrue(response.requireData().introduced.isNotEmpty())
        assertEquals("Query", response.requireData().__typename)
    }

}
