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

import example.codegen.LocaleTagCodec
import example.codegen.legacy.model.AllBooksQuery
import example.codegen.legacy.model.BookWithSellers
import example.codegen.legacy.model.EchoLocaleQuery
import example.codegen.legacy.model.EchoLocalesQuery
import example.codegen.legacy.model.ErrorDetails
import example.codegen.legacy.model.FragmentBooksQuery
import example.codegen.legacy.model.FragmentAbstractSignInMutation
import example.codegen.legacy.model.FragmentClassBooksQuery
import example.codegen.legacy.model.LocaleWire
import example.codegen.legacy.model.RecentBooksQuery
import example.codegen.legacy.model.SignInMutation
import example.codegen.legacy.model.SignUpInput
import example.codegen.legacy.model.SignUpMutation
import example.codegen.legacy.model.ValidationErrorCode
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.Locale

/**
 * The calls of the migration guide in the style APOLLO_LEGACY, read from Kotlin through properties: the "after" of the same test in the
 * default client style.
 */
@MicronautTest
class LegacyStyleTest(
    @GraphQLClient("/") private val http: GraphQLHttpClient,
    private val mapper: ObjectMapper,
    private val localeWire: LocaleWire
) {

    @Test
    fun aMutationIsBuiltWithBuildersAndTheWholeDataIsRead() {
        // tag::sign-up[]
        val response = http.executeBlocking(
            SignUpMutation.builder()
                .input(SignUpInput.builder().username("test").password("secret").firstName("Test").lastName("User").build())
                .build()
        )

        val payload = response.requireData().signUp
        val error = assertInstanceOf(SignUpMutation.AsValidationError::class.java, payload.error)
        assertEquals(ValidationErrorCode.DUPLICATE, error.validationCode)
        assertEquals("User with username test already exists.", error.message)
        assertEquals("ValidationError", error.__typename)
        assertNull(response.errors)
        // end::sign-up[]
    }

    @Test
    fun aBuilderHasThreeStatesForAPositionThatMayBeLeftOut() {
        // tag::presence[]
        val byDefault = http.executeBlocking(RecentBooksQuery.builder().build()).requireData().recentBooks.size
        val unlimited = http.executeBlocking(RecentBooksQuery.builder().limit(null).build()).requireData().recentBooks.size
        val two = http.executeBlocking(RecentBooksQuery.builder().limit(2).build()).requireData().recentBooks.size

        assertEquals(3, byDefault)
        assertEquals(5, unlimited)
        assertEquals(2, two)
        // end::presence[]
        assertEquals(5, http.executeBlocking(RecentBooksQuery.builder().limitInput(InputValue.nullValue()).build()).requireData().recentBooks.size)
        assertEquals("{}", mapper.writeValueAsString(RecentBooksQuery.builder().build().variables))
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).build().variables))
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksQuery.builder().limitInput(InputValue.of(2)).build().variables))
        assertEquals("{}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(2).limitInput(InputValue.omitted()).build().variables))
    }

    @Test
    fun anIfNotNullSetterChangesNothingForNullWhileThePlainSetterSendsNull() {
        assertEquals("{}", mapper.writeValueAsString(RecentBooksQuery.builder().limitIfNotNull(null).build().variables))
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).build().variables))
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksQuery.builder().limitIfNotNull(2).build().variables))
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(2).limitIfNotNull(null).build().variables))
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).limitIfNotNull(null).build().variables))
        assertEquals(3, http.executeBlocking(RecentBooksQuery.builder().limitIfNotNull(null).build()).requireData().recentBooks.size)
        assertEquals(5, http.executeBlocking(RecentBooksQuery.builder().limit(null).build()).requireData().recentBooks.size)
    }

    @Test
    fun aRequiredPositionThatWasNeverSetFailsWhenTheRequestIsBuilt() {
        val failure = assertThrows(IllegalStateException::class.java) { SignUpInput.builder().username("test").build() }

        assertEquals(true, failure.message!!.contains("SignUpInput.password"))
        assertThrows(IllegalStateException::class.java) { SignInMutation.builder().username("test").build() }
    }

    @Test
    fun aUnionMemberIsTestedWithIsOrAnExhaustiveWhen() {
        // tag::union[]
        val error: SignInMutation.Error = http.executeBlocking(SignInMutation.builder().username("test").password("wrong").build())
            .requireData().signIn.error!!

        val description = when (error) {
            is SignInMutation.AsValidationError -> "validation " + error.validationCode.rawValue()
            is SignInMutation.AsSecurityError -> "security " + error.securityCode.rawValue()
            is SignInMutation.AsError -> "other " + error.__typename
        }

        assertEquals("security INCORRECT_CREDENTIALS", description)
        // end::union[]
    }

    @Test
    fun theFragmentsOfARecordAreHeldByItsFragmentsAccessor() {
        // tag::fragments[]
        val book = http.executeBlocking(FragmentBooksQuery.builder().build()).requireData().allBooks[0]

        assertEquals(book.title, book.fragments.bookBasics.title)
        assertEquals(book.sellers.size, book.fragments.bookSellers.sellers.size)
        // end::fragments[]
    }

    @Test
    fun aFragmentIsOneClassOfTheFragmentPackageForEveryOperationThatSpreadsIt() {
        // tag::fragment-class[]
        val book = http.executeBlocking(FragmentClassBooksQuery.builder().build()).requireData().allBooks[0]

        val shared: BookWithSellers = book.fragments.bookWithSellers
        val seller: BookWithSellers.Seller = book.sellers[0]
        assertEquals(book.title, shared.title)
        assertEquals(seller.name, seller.fragments.sellerParts.name)
        // end::fragment-class[]
    }

    @Test
    fun aFragmentOnAnAbstractTypeIsASealedInterfaceAndTheValueCanBeCastToItsMembers() {
        // tag::fragment-abstract[]
        val data = http.executeBlocking(FragmentAbstractSignInMutation(FragmentAbstractSignInMutation.Variables("test", "wrong"))).requireData()

        val member = assertInstanceOf(FragmentAbstractSignInMutation.AsSecurityError::class.java, data.signIn.error)
        val details: ErrorDetails = member.fragments.errorDetails
        val security = assertInstanceOf(ErrorDetails.AsSecurityError::class.java, details)
        assertEquals("INCORRECT_CREDENTIALS", security.securityCode.rawValue())
        // end::fragment-abstract[]
    }

    @Test
    fun aScalarCodecOfTheBuildReadsAndWritesTheScalar() {
        // tag::scalar-codec[]
        val tag = Locale.forLanguageTag("pt-BR")

        val data = http.executeBlocking(EchoLocaleQuery.builder().tag(tag).build()).requireData()

        assertEquals(tag, data.echoLocale)
        assertInstanceOf(LocaleTagCodec::class.java, localeWire)
        // end::scalar-codec[]
    }

    @Test
    fun aScalarCodecReadsAListRootAndWritesAListArgument() {
        val tags = listOf(Locale.forLanguageTag("pt-BR"), Locale.forLanguageTag("en-US"))

        val data = http.executeBlocking(EchoLocalesQuery.builder().tags(tags).build()).requireData()

        assertEquals(tags, data.echoLocales)
    }

    @Test
    fun aQueryWithoutVariablesHasABuilderToo() {
        val data = http.executeBlocking(AllBooksQuery.builder().build()).requireData()

        assertEquals(5, data.allBooks.size)
    }
}
