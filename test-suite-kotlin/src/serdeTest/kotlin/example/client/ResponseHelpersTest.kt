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

import io.micronaut.graphql.tools.client.GraphQLResponse.Outcome
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Optional

/**
 * The helpers of a response, against the application: a partial result, the code of an error, and an error status.
 */
@MicronautTest
class ResponseHelpersTest(
    private val client: ExampleClient,
    private val recorder: RequestRecorder
) {

    @Test
    fun aSuccessfulResponseGivesItsDataAndPassesTheStatusCheck() = runBlocking {
        // tag::success[]
        val response = client.allBooks()

        val books = response.requireSuccessStatus().requireData()

        assertEquals(5, books.size)
        assertTrue(response.isSuccessStatus)
        assertFalse(response.hasErrors())
        assertFalse(response.isPartial)
        // end::success[]
    }

    @Test
    fun aPartialResultIsReturnedByRequireDataAndThrownByDataOrThrow() = runBlocking {
        // tag::partial[]
        val response = client.partial()

        assertTrue(response.hasErrors())
        assertTrue(response.isPartial)

        val data = response.requireData()
        assertEquals("introduced introduced", data.introduced)
        assertNull(data.unreliable)

        val failure = assertThrows(GraphQLErrorsException::class.java) { response.dataOrThrow() }
        assertEquals(listOf<Any>("unreliable"), failure.response!!.errors().first().path())
        // end::partial[]
    }

    @Test
    fun anErrorHasItsCodeAndTypedExtensions() = runBlocking {
        // tag::error-code[]
        val response = client.partial()

        val error = response.errors().first()

        assertEquals("INTERNAL_ERROR", error.code())
        assertEquals(listOf(error), response.errorsWithCode("INTERNAL_ERROR"))
        assertTrue(response.errorsWithCode("RATE_LIMITED").isEmpty())
        assertEquals(Optional.of("DataFetchingException"), error.extension("classification", String::class.java))
        assertEquals(Optional.empty<Int>(), error.extension("classification", Int::class.javaObjectType))
        // end::error-code[]
    }

    @Test
    fun anErrorStatusIsAValueUntilTheStatusIsRequired() = runBlocking {
        recorder.rejectNext(1)
        try {
            // tag::error-status[]
            val response = client.allBooks()

            assertFalse(response.isSuccessStatus)
            assertEquals(400, response.httpResponse()!!.code())

            val failure = assertThrows(GraphQLTransportException::class.java) { response.requireSuccessStatus() }
            assertEquals(400, failure.status)
            assertEquals("rejected by the test", failure.response!!.errors().first().message())
            // end::error-status[]
        } finally {
            recorder.rejectNext(0)
        }
    }

    @Test
    fun theOutcomeOfAResponseIsASuccessAPartialResultOrAFailure() = runBlocking {
        // tag::outcome[]
        val summary = when (val outcome = client.partial().outcome()) {
            is Outcome.Success -> "complete: " + outcome.data.introduced
            is Outcome.Partial -> outcome.data.introduced + " with " + outcome.errors.size + " error"
            is Outcome.Failure -> "failed: " + outcome.errors.first().message()
        }

        assertEquals("introduced introduced with 1 error", summary)
        // end::outcome[]
    }

    @Test
    fun aResponseWithoutDataIsAFailureOutcome() = runBlocking {
        recorder.rejectNext(1)
        try {
            // tag::outcome-failure[]
            val outcome = client.allBooks().outcome()

            val message = when (outcome) {
                is Outcome.Failure -> outcome.errors.first().message()
                else -> throw AssertionError("expected a failure, got $outcome")
            }
            assertEquals("rejected by the test", message)
            // end::outcome-failure[]
        } finally {
            recorder.rejectNext(0)
        }
    }

    @Test
    fun aSuccessOutcomeHoldsTheDataOfAResponseWithoutErrors() = runBlocking {
        val outcome = client.allBooks().outcome()

        assertTrue(outcome is Outcome.Success && outcome.data.size == 5)
    }

}
