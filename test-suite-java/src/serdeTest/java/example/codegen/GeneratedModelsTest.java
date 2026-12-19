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
package example.codegen;

import example.codegen.current.GeneratedClient;
import example.codegen.current.model.AllBooksAllBooks;
import example.codegen.current.model.ProfileName;
import example.codegen.current.model.RecentBooks;
import example.codegen.current.model.RecentBooksRecentBooks;
import example.codegen.current.model.RecentBooksVariables;
import example.codegen.current.model.SearchProfileSearchProfile;
import example.codegen.current.model.SecurityErrorCode;
import example.codegen.current.model.SignIn;
import example.codegen.current.model.SignInSignIn;
import example.codegen.current.model.SignInSignInErrorSecurityError;
import example.codegen.current.model.SignInVariables;
import example.codegen.current.model.SignUp;
import example.codegen.current.model.SignUpInput;
import example.codegen.current.model.SignUpSignUp;
import example.codegen.current.model.SignUpVariables;
import example.codegen.older.model.SignInSignInErrorOther;
import example.codegen.older.model.SignInSignInErrorValidationError;
import example.codegen.older.model.SignUpSignUpErrorValidationError;
import example.codegen.older.model.ValidationErrorCode;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MicronautTest
class GeneratedModelsTest {

    @Inject
    GeneratedClient client;

    @Inject
    @GraphQLClient("/")
    GraphQLHttpClient http;

    @Inject
    ObjectMapper mapper;

    @Test
    void theGeneratedInterfaceReturnsTheGeneratedModels() {
        List<SearchProfileSearchProfile> profiles = client.searchProfile("bob", InputValue.omitted());

        assertEquals(List.of(new SearchProfileSearchProfile("bob", "Bob Di")), profiles);
        ProfileName name = profiles.get(0);
        assertEquals("bob", name.username());
        assertEquals(5, client.allBooks().size());
        AllBooksAllBooks first = client.allBooks().get(0);
        assertTrue(first.sellers().size() > 0);
        assertEquals(Long.valueOf(42), client.echoLong(42L));
    }

    @Test
    void anOmittedVariableAppliesTheDefaultAnExplicitNullDoesNotAndAValueIsSent() throws IOException {
        List<RecentBooksRecentBooks> byDefault = client.recentBooks(InputValue.omitted());
        List<RecentBooksRecentBooks> unlimited = client.recentBooks(InputValue.nullValue());
        List<RecentBooksRecentBooks> two = client.recentBooks(InputValue.of(2));

        assertEquals(3, byDefault.size());
        assertEquals(5, unlimited.size());
        assertEquals(2, two.size());
        assertEquals("{}", mapper.writeValueAsString(new RecentBooksVariables(InputValue.omitted())));
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(new RecentBooksVariables(InputValue.nullValue())));
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(new RecentBooksVariables(InputValue.of(2))));
    }

    @Test
    void aGeneratedDescriptorRunsThroughTheClientWithoutTheInterface() {
        RecentBooks operation = new RecentBooks(new RecentBooksVariables(InputValue.of(1)));

        assertEquals("RecentBooks", operation.getName());
        assertEquals(OperationType.QUERY, operation.getKind());
        assertEquals("recentBooks", operation.getRootField());
        assertEquals(RecentBooks.DOCUMENT, operation.getDocument());
        assertEquals(64, operation.getHash().length());
        GraphQLResponse<List<RecentBooksRecentBooks>> response = http.executeBlocking(operation);
        assertEquals(1, response.dataOrThrow().size());
        assertEquals(200, response.httpResponse().code());
    }

    @Test
    void aMutationInputIsAGeneratedRecord() {
        SignUpSignUp payload = client.signUp(new SignUpInput("codegen-ada", "secret", "Ada", "Quill"));

        assertNull(payload.error());
        assertEquals("codegen-ada", payload.data().username());
        GraphQLResponse<SignUpSignUp> viaDescriptor = http.executeBlocking(
                new SignUp(new SignUpVariables(new SignUpInput("codegen-ada", "secret", "Ada", "Quill"))));
        assertEquals("ValidationError", viaDescriptor.dataOrThrow().error().__typename());
    }

    @Test
    void aKnownUnionMemberAndEnumConstantAreTyped() {
        SignInSignIn payload = client.signIn("test", "wrong");

        SignInSignInErrorSecurityError error = assertInstanceOf(SignInSignInErrorSecurityError.class, payload.error());
        assertEquals(SecurityErrorCode.INCORRECT_CREDENTIALS, error.securityCode());
        assertEquals("SecurityError", error.__typename());
        assertFalse(payload.error() instanceof OtherType);
        GraphQLResponse<SignInSignIn> viaDescriptor = http.executeBlocking(new SignIn(new SignInVariables("test", "test")));
        assertNull(viaDescriptor.dataOrThrow().error());
        assertEquals("test", viaDescriptor.dataOrThrow().data().username());
    }

    @Test
    void anUnknownEnumValueOfARealResponseIsTheDefaultConstant() {
        GraphQLResponse<example.codegen.older.model.SignUpSignUp> response = http.executeBlocking(
                new example.codegen.older.model.SignUp(new example.codegen.older.model.SignUpVariables(
                        new example.codegen.older.model.SignUpInput("test", "secret", "Test", "Test"))));

        SignUpSignUpErrorValidationError error = assertInstanceOf(SignUpSignUpErrorValidationError.class, response.dataOrThrow().error());
        assertEquals(ValidationErrorCode.UNKNOWN__, error.validationCode());
        assertTrue(error.message().length() > 0);
    }

    @Test
    void anUnknownTypenameOfARealResponseIsTheOtherRecord() {
        GraphQLResponse<example.codegen.older.model.SignInSignIn> response = http.executeBlocking(
                new example.codegen.older.model.SignIn(new example.codegen.older.model.SignInVariables("test", "wrong")));

        SignInSignInErrorOther error = assertInstanceOf(SignInSignInErrorOther.class, response.dataOrThrow().error());
        assertEquals("SecurityError", error.__typename());
    }

    @Test
    void aTypeTheSelectionDoesNotNameMatchesTheOtherTypeMarker() {
        GraphQLResponse<example.codegen.older.model.SignInSignIn> response = http.executeBlocking(
                new example.codegen.older.model.SignIn(new example.codegen.older.model.SignInVariables("test", "wrong")));

        // tag::other-type[]
        String described = switch (response.dataOrThrow().error()) {
            case SignInSignInErrorValidationError invalid -> "invalid: " + invalid.message();
            case OtherType other -> "other type: " + other.__typename();
            case null -> "no error";
        };
        // end::other-type[]

        assertEquals("other type: SecurityError", described);
    }

}
