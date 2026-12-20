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
import example.codegen.older.model.SignInSignInErrorOther
import example.codegen.older.model.SignInSignInErrorValidationError
import example.codegen.older.model.SignUpSignUpErrorValidationError
import example.codegen.older.model.ValidationErrorCode
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.OtherType
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

@MicronautTest
class GeneratedModelsTest extends Specification {

    @Inject
    GeneratedClient client

    @Inject
    @GraphQLClient('/')
    GraphQLHttpClient http

    @Inject
    ObjectMapper mapper

    def 'the generated interface returns the generated models'() {
        when:
        List<SearchProfileSearchProfile> profiles = client.searchProfile('bob', InputValue.omitted())
        ProfileName name = profiles[0]

        then:
        profiles == [new SearchProfileSearchProfile('bob', 'Bob Di')]
        name.username() == 'bob'
        client.allBooks().size() == 5
        !client.allBooks()[0].sellers().empty
        client.echoLong(42L) == 42L
    }

    def 'an omitted variable applies the default, an explicit null does not and a value is sent'() {
        expect:
        client.recentBooks(InputValue.omitted()).size() == 3
        client.recentBooks(InputValue.nullValue()).size() == 5
        client.recentBooks(InputValue.of(2)).size() == 2
        mapper.writeValueAsString(new RecentBooksVariables(InputValue.omitted())) == '{}'
        mapper.writeValueAsString(new RecentBooksVariables(InputValue.nullValue())) == '{"limit":null}'
        mapper.writeValueAsString(new RecentBooksVariables(InputValue.of(2))) == '{"limit":2}'
    }

    def 'a generated descriptor runs through the client without the interface'() {
        given:
        RecentBooks operation = new RecentBooks(new RecentBooksVariables(InputValue.of(1)))

        when:
        def response = http.executeBlocking(operation)

        then:
        operation.name == 'RecentBooks'
        operation.kind == OperationType.QUERY
        operation.rootField == 'recentBooks'
        operation.document == RecentBooks.DOCUMENT
        operation.hash.length() == 64
        response.dataOrThrow().size() == 1
        response.httpResponse().code() == 200
    }

    def 'a mutation input is a generated record'() {
        when:
        def payload = client.signUp(new SignUpInput('codegen-gus', 'secret', 'Gus', 'Quill'))
        def viaDescriptor = http.executeBlocking(new SignUp(new SignUpVariables(new SignUpInput('codegen-gus', 'secret', 'Gus', 'Quill'))))

        then:
        payload.error() == null
        payload.data().username() == 'codegen-gus'
        viaDescriptor.dataOrThrow().error().__typename() == 'ValidationError'
    }

    def 'a known union member and enum constant are typed'() {
        when:
        def payload = client.signIn('test', 'wrong')
        def viaDescriptor = http.executeBlocking(new SignIn(new SignInVariables('test', 'test')))

        then:
        payload.error() instanceof SignInSignInErrorSecurityError
        ((SignInSignInErrorSecurityError) payload.error()).securityCode() == SecurityErrorCode.INCORRECT_CREDENTIALS
        ((SignInSignInErrorSecurityError) payload.error()).__typename() == 'SecurityError'
        !(payload.error() instanceof OtherType)
        viaDescriptor.dataOrThrow().error() == null
        viaDescriptor.dataOrThrow().data().username() == 'test'
    }

    def 'an unknown enum value of a real response is the default constant'() {
        when:
        def response = http.executeBlocking(new example.codegen.older.model.SignUp(new example.codegen.older.model.SignUpVariables(
                new example.codegen.older.model.SignUpInput('test', 'secret', 'Test', 'Test'))))
        def error = response.dataOrThrow().error()

        then:
        error instanceof SignUpSignUpErrorValidationError
        ((SignUpSignUpErrorValidationError) error).validationCode() == ValidationErrorCode.UNKNOWN__
        !((SignUpSignUpErrorValidationError) error).message().empty
    }

    def 'an unknown typename of a real response is the other record'() {
        when:
        def response = http.executeBlocking(new example.codegen.older.model.SignIn(
                new example.codegen.older.model.SignInVariables('test', 'wrong')))
        def error = response.dataOrThrow().error()

        then:
        error instanceof SignInSignInErrorOther
        ((SignInSignInErrorOther) error).__typename() == 'SecurityError'
    }

    def 'a type that the selection does not name matches the OtherType marker'() {
        when:
        def response = http.executeBlocking(new example.codegen.older.model.SignIn(
                new example.codegen.older.model.SignInVariables('test', 'wrong')))
        def error = response.dataOrThrow().error()
        // tag::other-type[]
        String described
        switch (error) {
            case SignInSignInErrorValidationError:
                described = 'invalid: ' + ((SignInSignInErrorValidationError) error).message()
                break
            case OtherType:
                described = 'other type: ' + ((OtherType) error).__typename()
                break
            default:
                described = 'no error'
        }
        // end::other-type[]

        then:
        described == 'other type: SecurityError'
    }

}
