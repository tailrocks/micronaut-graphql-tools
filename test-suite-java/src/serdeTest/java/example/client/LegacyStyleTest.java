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
package example.client;

import example.codegen.LocaleTagCodec;
import example.codegen.legacy.model.AllBooksQuery;
import example.codegen.legacy.model.BookWithSellers;
import example.codegen.legacy.model.EchoLocaleQuery;
import example.codegen.legacy.model.EchoLocalesQuery;
import example.codegen.legacy.model.ErrorDetails;
import example.codegen.legacy.model.FragmentBooksQuery;
import example.codegen.legacy.model.FragmentAbstractSignInMutation;
import example.codegen.legacy.model.FragmentClassBooksQuery;
import example.codegen.legacy.model.LocaleWire;
import example.codegen.legacy.model.RecentBooksQuery;
import example.codegen.legacy.model.SignInMutation;
import example.codegen.legacy.model.SignUpInput;
import example.codegen.legacy.model.SignUpMutation;
import example.codegen.legacy.model.ValidationErrorCode;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The calls of the migration guide in the style APOLLO_LEGACY: the "after" of the same test in the default client style.
 */
@MicronautTest
class LegacyStyleTest {

    @Inject
    @GraphQLClient("/")
    GraphQLHttpClient http;

    @Inject
    ObjectMapper mapper;

    @Inject
    LocaleWire localeWire;

    @Test
    void aMutationIsBuiltWithBuildersAndTheWholeDataIsRead() {
        // tag::sign-up[]
        GraphQLResponse<SignUpMutation.Data> response = http.executeBlocking(SignUpMutation.builder()
                .input(SignUpInput.builder().username("test").password("secret").firstName("Test").lastName("User").build())
                .build());

        SignUpMutation.SignUp payload = response.data().signUp();
        SignUpMutation.AsValidationError error = assertInstanceOf(SignUpMutation.AsValidationError.class, payload.error());
        assertEquals(ValidationErrorCode.DUPLICATE, error.validationCode());
        assertEquals("User with username test already exists.", error.message());
        assertEquals("ValidationError", error.__typename());
        assertNull(response.getErrors());
        // end::sign-up[]
    }

    @Test
    void aBuilderHasThreeStatesForAPositionThatMayBeLeftOut() throws IOException {
        // tag::presence[]
        int byDefault = http.executeBlocking(RecentBooksQuery.builder().build()).dataOrThrow().recentBooks().size();
        int unlimited = http.executeBlocking(RecentBooksQuery.builder().limit(null).build()).dataOrThrow().recentBooks().size();
        int two = http.executeBlocking(RecentBooksQuery.builder().limit(2).build()).dataOrThrow().recentBooks().size();

        assertEquals(3, byDefault);
        assertEquals(5, unlimited);
        assertEquals(2, two);
        // end::presence[]
        assertEquals(5, http.executeBlocking(RecentBooksQuery.builder().limitInput(InputValue.nullValue()).build()).dataOrThrow().recentBooks().size());
        assertEquals("{}", mapper.writeValueAsString(RecentBooksQuery.builder().build().getVariables()));
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).build().getVariables()));
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksQuery.builder().limitInput(InputValue.of(2)).build().getVariables()));
        assertEquals("{}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(2).limitInput(InputValue.omitted()).build().getVariables()));
    }

    @Test
    void anIfNotNullSetterChangesNothingForNullWhileThePlainSetterSendsNull() throws IOException {
        assertEquals("{}", mapper.writeValueAsString(RecentBooksQuery.builder().limitIfNotNull(null).build().getVariables()));
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).build().getVariables()));
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksQuery.builder().limitIfNotNull(2).build().getVariables()));
        assertEquals("{\"limit\":2}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(2).limitIfNotNull(null).build().getVariables()));
        assertEquals("{\"limit\":null}", mapper.writeValueAsString(RecentBooksQuery.builder().limit(null).limitIfNotNull(null).build().getVariables()));
        assertEquals(3, http.executeBlocking(RecentBooksQuery.builder().limitIfNotNull(null).build()).dataOrThrow().recentBooks().size());
        assertEquals(5, http.executeBlocking(RecentBooksQuery.builder().limit(null).build()).dataOrThrow().recentBooks().size());
    }

    @Test
    void aRequiredPositionThatWasNeverSetFailsWhenTheRequestIsBuilt() {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> SignUpInput.builder().username("test").build());

        assertEquals(true, failure.getMessage().contains("SignUpInput.password"));
        assertThrows(IllegalStateException.class, () -> SignInMutation.builder().username("test").build());
    }

    @Test
    void aUnionMemberIsTestedWithInstanceofOrAnExhaustiveSwitch() {
        // tag::union[]
        SignInMutation.Error error = http.executeBlocking(SignInMutation.builder().username("test").password("wrong").build())
                .dataOrThrow().signIn().error();

        String description = switch (error) {
            case SignInMutation.AsValidationError validation -> "validation " + validation.validationCode().rawValue();
            case SignInMutation.AsSecurityError security -> "security " + security.securityCode().rawValue();
            case SignInMutation.AsError other -> "other " + other.__typename();
        };

        assertEquals("security INCORRECT_CREDENTIALS", description);
        // end::union[]
    }

    @Test
    void theFragmentsOfARecordAreHeldByItsFragmentsAccessor() {
        // tag::fragments[]
        FragmentBooksQuery.AllBook book = http.executeBlocking(FragmentBooksQuery.builder().build()).dataOrThrow().allBooks().get(0);

        assertEquals(book.title(), book.fragments().bookBasics().title());
        assertEquals(book.sellers().size(), book.fragments().bookSellers().sellers().size());
        // end::fragments[]
    }

    @Test
    void aFragmentIsOneClassOfTheFragmentPackageForEveryOperationThatSpreadsIt() {
        // tag::fragment-class[]
        FragmentClassBooksQuery.AllBook book = http.executeBlocking(FragmentClassBooksQuery.builder().build()).dataOrThrow().allBooks().get(0);

        BookWithSellers shared = book.fragments().bookWithSellers();
        BookWithSellers.Seller seller = book.sellers().get(0);
        assertEquals(book.title(), shared.title());
        assertEquals(seller.name(), seller.fragments().sellerParts().name());
        // end::fragment-class[]
    }

    @Test
    void aFragmentOnAnAbstractTypeIsASealedInterfaceAndTheValueCanBeCastToItsMembers() {
        // tag::fragment-abstract[]
        FragmentAbstractSignInMutation.Data data = http.executeBlocking(
                new FragmentAbstractSignInMutation(new FragmentAbstractSignInMutation.Variables("test", "wrong"))).dataOrThrow();

        FragmentAbstractSignInMutation.AsSecurityError member = assertInstanceOf(FragmentAbstractSignInMutation.AsSecurityError.class, data.signIn().error());
        ErrorDetails details = member.fragments().errorDetails();
        ErrorDetails.AsSecurityError security = assertInstanceOf(ErrorDetails.AsSecurityError.class, details);
        assertEquals("INCORRECT_CREDENTIALS", security.securityCode().rawValue());
        // end::fragment-abstract[]
    }

    @Test
    void aScalarCodecOfTheBuildReadsAndWritesTheScalar() {
        // tag::scalar-codec[]
        Locale tag = Locale.forLanguageTag("pt-BR");

        EchoLocaleQuery.Data data = http.executeBlocking(EchoLocaleQuery.builder().tag(tag).build()).dataOrThrow();

        assertEquals(tag, data.echoLocale());
        assertInstanceOf(LocaleTagCodec.class, localeWire);
        // end::scalar-codec[]
    }

    @Test
    void aScalarCodecReadsAListRootAndWritesAListArgument() {
        List<Locale> tags = List.of(Locale.forLanguageTag("pt-BR"), Locale.forLanguageTag("en-US"));

        EchoLocalesQuery.Data data = http.executeBlocking(EchoLocalesQuery.builder().tags(tags).build()).dataOrThrow();

        assertEquals(tags, data.echoLocales());
    }

    @Test
    void aQueryWithoutVariablesHasABuilderToo() {
        AllBooksQuery.Data data = http.executeBlocking(AllBooksQuery.builder().build()).dataOrThrow();

        assertEquals(5, data.allBooks().size());
    }

}
