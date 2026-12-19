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
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

/**
 * The calls of the migration guide in the style APOLLO_LEGACY, read from Groovy: the "after" of the same test in the default client style.
 */
@MicronautTest
class LegacyStyleTest extends Specification {

    @Inject
    @GraphQLClient('/')
    GraphQLHttpClient http

    @Inject
    ObjectMapper mapper

    @Inject
    LocaleWire localeWire

    def 'a mutation is built with builders and the whole data is read'() {
        expect:
        // tag::sign-up[]
        def response = http.executeBlocking(SignUpMutation.builder()
                .input(SignUpInput.builder().username('test').password('secret').firstName('Test').lastName('User').build())
                .build())

        def payload = response.data.signUp()
        payload.error() instanceof SignUpMutation.AsValidationError
        ((SignUpMutation.AsValidationError) payload.error()).validationCode() == ValidationErrorCode.DUPLICATE
        payload.error().message() == 'User with username test already exists.'
        payload.error().__typename() == 'ValidationError'
        response.getErrors() == null
        // end::sign-up[]
    }

    def 'a builder has three states for a position that may be left out'() {
        expect:
        // tag::presence[]
        def byDefault = http.executeBlocking(RecentBooksQuery.builder().build()).dataOrThrow().recentBooks().size()
        def unlimited = http.executeBlocking(RecentBooksQuery.builder().limit(null).build()).dataOrThrow().recentBooks().size()
        def two = http.executeBlocking(RecentBooksQuery.builder().limit(2).build()).dataOrThrow().recentBooks().size()

        byDefault == 3
        unlimited == 5
        two == 2
        // end::presence[]
        http.executeBlocking(RecentBooksQuery.builder().limitInput(InputValue.nullValue()).build()).dataOrThrow().recentBooks().size() == 5
        mapper.writeValueAsString(RecentBooksQuery.builder().build().variables) == '{}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).build().variables) == '{"limit":null}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limitInput(InputValue.of(2)).build().variables) == '{"limit":2}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limit(2).limitInput(InputValue.omitted()).build().variables) == '{}'
    }

    def 'an IfNotNull setter changes nothing for null while the plain setter sends null'() {
        expect:
        mapper.writeValueAsString(RecentBooksQuery.builder().limitIfNotNull(null).build().variables) == '{}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).build().variables) == '{"limit":null}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limitIfNotNull(2).build().variables) == '{"limit":2}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limit(2).limitIfNotNull(null).build().variables) == '{"limit":2}'
        mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).limitIfNotNull(null).build().variables) == '{"limit":null}'
        http.executeBlocking(RecentBooksQuery.builder().limitIfNotNull(null).build()).dataOrThrow().recentBooks().size() == 3
        http.executeBlocking(RecentBooksQuery.builder().limit(null).build()).dataOrThrow().recentBooks().size() == 5
    }

    def 'a required position that was never set fails when the request is built'() {
        when:
        SignUpInput.builder().username('test').build()

        then:
        IllegalStateException failure = thrown()
        failure.message.contains('SignUpInput.password')

        when:
        SignInMutation.builder().username('test').build()

        then:
        thrown(IllegalStateException)
    }

    def 'a union member is tested with instanceof or a switch'() {
        expect:
        // tag::union[]
        def error = http.executeBlocking(SignInMutation.builder().username('test').password('wrong').build())
                .dataOrThrow().signIn().error()

        String description
        switch (error) {
            case SignInMutation.AsValidationError:
                description = 'validation ' + ((SignInMutation.AsValidationError) error).validationCode().rawValue()
                break
            case SignInMutation.AsSecurityError:
                description = 'security ' + ((SignInMutation.AsSecurityError) error).securityCode().rawValue()
                break
            default:
                description = 'other ' + error.__typename()
        }

        description == 'security INCORRECT_CREDENTIALS'
        // end::union[]
    }

    def 'the fragments of a record are held by its fragments accessor'() {
        expect:
        // tag::fragments[]
        def book = http.executeBlocking(FragmentBooksQuery.builder().build()).dataOrThrow().allBooks()[0]

        book.fragments().bookBasics().title() == book.title()
        book.fragments().bookSellers().sellers().size() == book.sellers().size()
        // end::fragments[]
    }

    def 'a fragment is one class of the fragment package for every operation that spreads it'() {
        expect:
        // tag::fragment-class[]
        def book = http.executeBlocking(FragmentClassBooksQuery.builder().build()).dataOrThrow().allBooks()[0]

        BookWithSellers shared = book.fragments().bookWithSellers()
        BookWithSellers.Seller seller = book.sellers()[0]
        shared.title() == book.title()
        seller.fragments().sellerParts().name() == seller.name()
        // end::fragment-class[]
    }

    def 'a fragment on an abstract type is a sealed interface and the value can be cast to its members'() {
        expect:
        // tag::fragment-abstract[]
        def data = http.executeBlocking(new FragmentAbstractSignInMutation(new FragmentAbstractSignInMutation.Variables('test', 'wrong'))).dataOrThrow()

        def member = data.signIn().error()
        member instanceof FragmentAbstractSignInMutation.AsSecurityError
        ErrorDetails details = member.fragments().errorDetails()
        details instanceof ErrorDetails.AsSecurityError
        ((ErrorDetails.AsSecurityError) details).securityCode().rawValue() == 'INCORRECT_CREDENTIALS'
        // end::fragment-abstract[]
    }

    def 'a scalar codec of the build reads and writes the scalar'() {
        expect:
        // tag::scalar-codec[]
        def tag = Locale.forLanguageTag('pt-BR')

        def data = http.executeBlocking(EchoLocaleQuery.builder().tag(tag).build()).dataOrThrow()

        data.echoLocale() == tag
        localeWire instanceof LocaleTagCodec
        // end::scalar-codec[]
    }

    def 'a scalar codec reads a list root and writes a list argument'() {
        given:
        def tags = [Locale.forLanguageTag('pt-BR'), Locale.forLanguageTag('en-US')]

        expect:
        http.executeBlocking(EchoLocalesQuery.builder().tags(tags).build()).dataOrThrow().echoLocales() == tags
    }

    def 'a query without variables has a builder too'() {
        expect:
        http.executeBlocking(AllBooksQuery.builder().build()).dataOrThrow().allBooks().size() == 5
    }
}
