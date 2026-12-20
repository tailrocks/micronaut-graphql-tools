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
package example.tester;

import io.micronaut.graphql.tools.testing.GraphQLTestResponse;
import io.micronaut.graphql.tools.testing.GraphQLTester;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

abstract class TesterHandlingSpec {

    @Inject
    GraphQLTester tester;

    // tag::data[]
    @Test
    void aQueryReturnsItsData() {
        GraphQLTestResponse response = tester.execute("{ testerBook(id: \"b1\") { id title } }");

        response.assertNoErrors()
                .assertPath("testerBook.title", "Book b1")
                .assertPath("testerBook", Map.of("id", "b1", "title", "Book b1"));
        assertEquals("b1", response.path("testerBook.id", String.class).orElseThrow());
    }
    // end::data[]
    // tag::variables[]
    @Test
    void variablesAndTheOperationNameAreSent() {
        tester.request("query Pages($count: Int!) { testerPages(count: $count) } query Other { testerPages(count: 1) }")
                .operationName("Pages")
                .variable("count", 21)
                .execute()
                .assertNoErrors()
                .assertPath("testerPages", 42);
    }
    // end::variables[]
    // tag::errors[]
    @Test
    void anExceptionOfAResolverIsAnErrorOfItsField() {
        GraphQLTestResponse response = tester.execute("{ testerFailing }");

        response.assertErrorCount(1).assertErrorPath("testerFailing").assertErrorExtension("code", "INTERNAL_ERROR")
                .assertPathNull("testerFailing");
        assertEquals(1, response.getErrors().size());
    }
    // end::errors[]
    // tag::context[]
    @Test
    void aContextValueReachesTheResolver() {
        tester.request("{ testerWhoAmI }").context("tester.user", "alice").execute()
                .assertNoErrors()
                .assertPath("testerWhoAmI", "alice");
    }
    // end::context[]
    // tag::extensions[]
    @Test
    void extensionsReachTheContributor() {
        tester.request("{ testerQueryHash }")
                .extension("persistedQuery", Map.of("version", 1, "sha256Hash", "abc123"))
                .execute()
                .assertNoErrors()
                .assertPath("testerQueryHash", "abc123");
    }
    // end::extensions[]

}
