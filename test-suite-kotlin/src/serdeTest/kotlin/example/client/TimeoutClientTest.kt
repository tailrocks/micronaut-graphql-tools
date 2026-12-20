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

import example.client.ServiceClient.Viewer
import io.micronaut.graphql.tools.client.GraphQLClientAttributes
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.Duration

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TimeoutClientTest : TestPropertyProvider {

    @Inject
    lateinit var client: TimeoutClient

    @Inject
    @field:GraphQLClient(value = "/", endpoint = "/slow/graphql")
    lateinit var lowLevel: GraphQLHttpClient

    @Inject
    lateinit var server: SlowServer

    override fun getProperties(): Map<String, String> =
        mapOf("micronaut.server.port" to "-1", "example.client.viewer-timeout" to "300ms")

    @AfterEach
    fun fastServer() {
        server.delay(Duration.ZERO)
    }

    @Test
    fun aSlowCallFailsAtItsDeadline() {
        server.delay(Duration.ofSeconds(2))
        // tag::declarative[]
        val failure = assertThrows(GraphQLTransportException::class.java) { runBlocking { client.quick() } }

        assertTrue(failure.isTimeout)
        assertEquals("transport-timeout", failure.code)
        // end::declarative[]
        // the deadline can come from a property, and an operation without one waits for the transport
        assertTrue(assertThrows(GraphQLTransportException::class.java) { runBlocking { client.configurable() } }.isTimeout)
        assertEquals(Viewer("bob"), runBlocking { client.unbounded() })
    }

    @Test
    fun aFastCallIsNotAffected() = runBlocking {
        client.unbounded()
        assertEquals(Viewer("bob"), client.quick())
    }

    @Test
    fun aRequestCarriesItsDeadline() {
        server.delay(Duration.ofSeconds(2))
        // tag::request[]
        val request = GraphQLRequest.builder()
            .document("{ currentUser { username } }")
            .timeout(Duration.ofMillis(300))
            .build()

        val failure = assertThrows(GraphQLTransportException::class.java) { lowLevel.executeBlocking(request) }

        assertTrue(failure.isTimeout)
        // end::request[]
    }

    @Test
    fun anAttributeBoundsACallThatHasNoRequest() {
        server.delay(Duration.ofSeconds(2))
        val request = GraphQLRequest.builder().document("{ currentUser { username } }").build()
        // tag::attribute[]
        val failure = assertThrows(GraphQLTransportException::class.java) {
            lowLevel.executeBlocking(request) { http -> http.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofMillis(300)) }
        }

        assertTrue(failure.isTimeout)
        // end::attribute[]
        assertFalse(lowLevel.executeBlocking(request).hasErrors())
    }

}
