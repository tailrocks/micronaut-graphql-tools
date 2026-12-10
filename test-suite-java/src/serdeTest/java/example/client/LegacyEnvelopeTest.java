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

import example.codegen.legacy.model.AllBooksQuery;
import example.codegen.legacy.model.PartialQuery;
import io.micronaut.context.annotation.Property;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.ResponseFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The envelope of a legacy-style call and the wrapper of the application over a session.
 */
@MicronautTest
@Property(name = "micronaut.graphql.tools.client.max-session-cookies", value = "2")
@Property(name = "micronaut.graphql.tools.client.max-session-cookie-bytes", value = "8")
class LegacyEnvelopeTest {

    @Inject
    @GraphQLClient("/")
    GraphQLHttpClient http;

    @Inject
    RequestRecorder recorder;

    @Test
    void aSessionRejectsOversizedCookiesAndEvictsTheOldestAtItsConfiguredLimit() {
        GraphQLSession session = http.newSession();
        AllBooksQuery operation = AllBooksQuery.builder().build();

        session.executeBlocking(operation, request -> request.header("X-Test-Set-Cookie", "a=1"));
        session.executeBlocking(operation, request -> request.header("X-Test-Set-Cookie", "b=2"));
        session.executeBlocking(operation, request -> request.header("X-Test-Set-Cookie", "big=12345"));
        session.executeBlocking(operation, request -> request.header("X-Test-Set-Cookie", "c=3"));
        assertEquals("a=1; b=2", recorder.header("Cookie"));

        session.executeBlocking(operation);
        assertEquals("b=2; c=3", recorder.header("Cookie"));
    }

    @Test
    void aCleanResponseHasNoErrorsAndAResponseWithErrorsHasThemAndThePartialData() {
        // tag::envelope[]
        GraphQLResponse<AllBooksQuery.Data> clean = http.executeBlocking(AllBooksQuery.builder().build());

        assertEquals(5, clean.getData().allBooks().size());
        assertNull(clean.getErrors());

        GraphQLResponse<PartialQuery.Data> partial = http.executeBlocking(PartialQuery.builder().build());

        assertEquals("unreliable", partial.getErrors().get(0).path().get(0));
        assertNull(partial.getData().unreliable());
        assertTrue(partial.getData().introduced().length() > 0);
        // end::envelope[]
    }

    @Test
    void theWrapperOfTheApplicationSendsTheHeaderKeepsTheCookieAndMapsTheErrors() {
        // tag::wrapper-use[]
        LibraryApi api = new LibraryApi(http, "books");

        AllBooksQuery.Data data = api.call(AllBooksQuery.builder().build());

        assertEquals(5, data.allBooks().size());
        assertEquals("books", recorder.header("X-Tenant"));
        assertEquals("sid", api.cookies().get(0).name());

        api.call(AllBooksQuery.builder().build());

        assertEquals("sid=abc", recorder.header("Cookie"));

        api.signOut();
        api.call(AllBooksQuery.builder().build());

        assertNull(recorder.header("Cookie"));

        LibraryApiException failure = assertThrows(LibraryApiException.class, () -> api.call(PartialQuery.builder().build()));

        assertEquals("unreliable", failure.errors().get(0).path().get(0));
        assertNotNull(failure.partialData());
        // end::wrapper-use[]
    }

    @Test
    void theWrapperReturnsItsOwnResponseClassWithTheStatusAndAHeaderOfTheReply() {
        // tag::wrapper-status[]
        LibraryApi api = new LibraryApi(http, "books", List.of(GraphQLSession.Cookie.of("lang", "en")));

        LibraryResult<AllBooksQuery.Data> clean = api.execute(AllBooksQuery.builder().build());

        assertEquals("lang=en", recorder.header("Cookie"));
        assertEquals(5, clean.data().allBooks().size());
        assertNull(clean.errors());
        assertFalse(clean.hasErrors());
        assertEquals(200, clean.status());
        assertTrue(clean.contentType().contains("json"));

        LibraryResult<PartialQuery.Data> partial = api.execute(PartialQuery.builder().build());

        assertTrue(partial.hasErrors());
        assertEquals("unreliable", partial.errors().get(0).path().get(0));
        assertNull(partial.data().unreliable());
        // end::wrapper-status[]
    }

    @Test
    void aReplyBelowGraphQLIsTheExceptionOfTheApplicationWithTheStatus() {
        LibraryApi api = new LibraryApi(http, "books");
        try {
            // tag::wrapper-transport-error[]
            recorder.failNext(1);

            LibraryApiException failure = assertThrows(LibraryApiException.class, () -> api.execute(AllBooksQuery.builder().build()));

            assertEquals(503, failure.status());
            assertInstanceOf(GraphQLTransportException.class, failure.getCause());
            // end::wrapper-transport-error[]
        } finally {
            recorder.failNext(0);
        }
    }

    @Test
    void aNonSuccessReplyWithAGraphQLBodyIsAResponseWithItsErrorsAndStatus() {
        LibraryApi api = new LibraryApi(http, "books");
        try {
            recorder.rejectNext(1);

            LibraryResult<AllBooksQuery.Data> result = api.execute(AllBooksQuery.builder().build());

            assertEquals(400, result.status());
            assertTrue(result.hasErrors());
            assertEquals("rejected by the test", result.errors().get(0).getMessage());
            assertNull(result.data());
        } finally {
            recorder.rejectNext(0);
        }
    }

    @ServerFilter("/graphql")
    static class CookieResponse {
        @ResponseFilter
        void setCookie(HttpRequest<?> request, MutableHttpResponse<?> response) {
            request.getHeaders().getAll("X-Test-Set-Cookie").forEach(cookie -> response.header(HttpHeaders.SET_COOKIE, cookie));
        }
    }
}
