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

import example.AbstractTest;
import example.client.ExampleClient.Book;
import example.client.ExampleClient.Partial;
import io.micronaut.graphql.tools.client.GraphQLError;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The helpers of a response, against the application: a partial result, the code of an error, and an error status.
 */
@MicronautTest
class ResponseHelpersTest extends AbstractTest {

    @Inject
    RequestRecorder recorder;

    @Test
    void aSuccessfulResponseGivesItsDataAndPassesTheStatusCheck() {
        // tag::success[]
        GraphQLResponse<List<Book>> response = client.allBooks();

        List<Book> books = response.requireSuccessStatus().requireData();

        assertEquals(5, books.size());
        assertTrue(response.isSuccessStatus());
        assertFalse(response.hasErrors());
        assertFalse(response.isPartial());
        // end::success[]
    }

    @Test
    void aPartialResultIsReturnedByRequireDataAndThrownByDataOrThrow() {
        // tag::partial[]
        GraphQLResponse<Partial> response = client.partial();

        assertTrue(response.hasErrors());
        assertTrue(response.isPartial());

        Partial data = response.requireData();
        assertEquals("introduced introduced", data.introduced());
        assertNull(data.unreliable());

        GraphQLErrorsException failure = assertThrows(GraphQLErrorsException.class, response::dataOrThrow);
        assertEquals(List.of("unreliable"), failure.getResponse().errors().getFirst().path());
        // end::partial[]
    }

    @Test
    void anErrorHasItsCodeAndTypedExtensions() {
        // tag::error-code[]
        GraphQLResponse<Partial> response = client.partial();

        GraphQLError error = response.errors().getFirst();

        assertEquals("INTERNAL_ERROR", error.code());
        assertEquals(List.of(error), response.errorsWithCode("INTERNAL_ERROR"));
        assertTrue(response.errorsWithCode("RATE_LIMITED").isEmpty());
        assertEquals(Optional.of("DataFetchingException"), error.extension("classification", String.class));
        assertEquals(Optional.empty(), error.extension("classification", Integer.class));
        // end::error-code[]
    }

    @Test
    void anErrorStatusIsAValueUntilTheStatusIsRequired() {
        recorder.rejectNext(1);
        try {
            // tag::error-status[]
            GraphQLResponse<List<Book>> response = client.allBooks();

            assertFalse(response.isSuccessStatus());
            assertEquals(400, response.httpResponse().code());

            GraphQLTransportException failure = assertThrows(GraphQLTransportException.class, response::requireSuccessStatus);
            assertEquals(400, failure.getStatus());
            assertEquals("rejected by the test", failure.getResponse().errors().getFirst().message());
            // end::error-status[]
        } finally {
            recorder.rejectNext(0);
        }
    }

}
