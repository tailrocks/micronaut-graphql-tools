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

import example.codegen.legacy.model.AllBooksQuery
import example.codegen.legacy.model.PartialQuery
import io.micronaut.context.annotation.Property
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.annotation.ResponseFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The envelope of a legacy-style call and the wrapper of the application over a session.
 */
@MicronautTest
@Property(name = "micronaut.graphql.tools.client.max-session-cookies", value = "2")
@Property(name = "micronaut.graphql.tools.client.max-session-cookie-bytes", value = "8")
class LegacyEnvelopeTest(
    @GraphQLClient("/") private val http: GraphQLHttpClient,
    private val recorder: RequestRecorder
) {

    @Test
    fun aSessionRejectsOversizedCookiesAndEvictsTheOldestAtItsConfiguredLimit() {
        val session = http.newSession()
        val operation = AllBooksQuery.builder().build()

        session.executeBlocking(operation) { it.header("X-Test-Set-Cookie", "a=1") }
        session.executeBlocking(operation) { it.header("X-Test-Set-Cookie", "b=2") }
        session.executeBlocking(operation) { it.header("X-Test-Set-Cookie", "big=12345") }
        session.executeBlocking(operation) { it.header("X-Test-Set-Cookie", "c=3") }
        assertEquals("a=1; b=2", recorder.header("Cookie"))

        session.executeBlocking(operation)
        assertEquals("b=2; c=3", recorder.header("Cookie"))
    }

    @ServerFilter("/graphql")
    class CookieResponse {
        @ResponseFilter
        fun setCookie(request: HttpRequest<*>, response: MutableHttpResponse<*>) {
            request.headers.getAll("X-Test-Set-Cookie").forEach { response.header(HttpHeaders.SET_COOKIE, it) }
        }
    }

    @Test
    fun aCleanResponseHasNoErrorsAndAResponseWithErrorsHasThemAndThePartialData() {
        // tag::envelope[]
        val clean = http.executeBlocking(AllBooksQuery.builder().build())

        assertEquals(5, clean.requireData().allBooks.size)
        assertNull(clean.errors)

        val partial = http.executeBlocking(PartialQuery.builder().build())

        assertEquals("unreliable", partial.errors!![0].path()[0])
        assertNull(partial.requireData().unreliable)
        assertTrue(partial.requireData().introduced.isNotEmpty())
        // end::envelope[]
    }

    @Test
    fun theWrapperOfTheApplicationSendsTheHeaderKeepsTheCookieAndMapsTheErrors() {
        // tag::wrapper-use[]
        val api = LibraryApi(http, "books")

        val data = api.call(AllBooksQuery.builder().build())

        assertEquals(5, data.allBooks.size)
        assertEquals("books", recorder.header("X-Tenant"))
        assertEquals("sid", api.cookies()[0].name)

        api.call(AllBooksQuery.builder().build())

        assertEquals("sid=abc", recorder.header("Cookie"))

        api.signOut()
        api.call(AllBooksQuery.builder().build())

        assertNull(recorder.header("Cookie"))

        val failure = assertThrows(LibraryApiException::class.java) { api.call(PartialQuery.builder().build()) }

        assertEquals("unreliable", failure.errors[0].path()[0])
        assertNotNull(failure.partialData)
        // end::wrapper-use[]
    }

    @Test
    fun theWrapperReturnsItsOwnResponseClassWithTheStatusAndAHeaderOfTheReply() {
        // tag::wrapper-status[]
        val api = LibraryApi(http, "books", listOf(GraphQLSession.Cookie.of("lang", "en")))

        val clean = api.execute(AllBooksQuery.builder().build())

        assertEquals("lang=en", recorder.header("Cookie"))
        assertEquals(5, clean.data!!.allBooks.size)
        assertNull(clean.errors)
        assertFalse(clean.hasErrors())
        assertEquals(200, clean.status)
        assertTrue(clean.contentType!!.contains("json"))

        val partial = api.execute(PartialQuery.builder().build())

        assertTrue(partial.hasErrors())
        assertEquals("unreliable", partial.errors!![0].path()[0])
        assertNull(partial.data!!.unreliable)
        // end::wrapper-status[]
    }

    @Test
    fun aReplyBelowGraphQLIsTheExceptionOfTheApplicationWithTheStatus() {
        val api = LibraryApi(http, "books")
        try {
            // tag::wrapper-transport-error[]
            recorder.failNext(1)

            val failure = assertThrows(LibraryApiException::class.java) { api.execute(AllBooksQuery.builder().build()) }

            assertEquals(503, failure.status)
            assertInstanceOf(GraphQLTransportException::class.java, failure.cause)
            // end::wrapper-transport-error[]
        } finally {
            recorder.failNext(0)
        }
    }

    @Test
    fun aNonSuccessReplyWithAGraphQLBodyIsAResponseWithItsErrorsAndStatus() {
        val api = LibraryApi(http, "books")
        try {
            recorder.rejectNext(1)

            val result = api.execute(AllBooksQuery.builder().build())

            assertEquals(400, result.status)
            assertTrue(result.hasErrors())
            assertEquals("rejected by the test", result.errors!![0].message)
            assertNull(result.data)
        } finally {
            recorder.rejectNext(0)
        }
    }
}
