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

import com.sun.net.httpserver.HttpServer
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.InetSocketAddress
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UndecodableBodyTest : TestPropertyProvider {

    private lateinit var server: HttpServer

    @Volatile
    private var status = 200

    @Volatile
    private var body = ""

    @Inject
    @GraphQLClient("proxy")
    lateinit var client: GraphQLHttpClient

    override fun getProperties(): Map<String, String> {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        return mapOf(
            "micronaut.server.port" to "-1",
            "micronaut.http.services.proxy.read-timeout" to "30s",
            "micronaut.http.services.proxy.url" to "http://localhost:${server.address.port}"
        )
    }

    @AfterAll
    fun stop() {
        server.stop(0)
    }

    private fun failureOfASessionCall(answerStatus: Int, answerBody: String): Throwable {
        status = answerStatus
        body = answerBody
        val session = client.newSession()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val e = assertThrows(ExecutionException::class.java) {
                executor.submit<Any> { session.executeBlocking(GraphQLRequest.builder().document("{ a }").build()) }.get(2, TimeUnit.SECONDS)
            }
            return e.cause!!
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun aPlainTextBodyDeclaredAsJsonOnAFailureStatusIsATransportFailure() {
        // tag::plain-body[]
        val e = assertInstanceOf(GraphQLTransportException::class.java, failureOfASessionCall(502, "Bad Gateway"))

        assertEquals(502, e.status)
        assertEquals("Bad Gateway", e.body)
        assertTrue(e.headers.get("Content-Type")!!.startsWith("application/json"))
        // end::plain-body[]
    }

    @Test
    fun theBodyOfAFailureIsBounded() {
        val e = assertInstanceOf(GraphQLTransportException::class.java, failureOfASessionCall(502, "x".repeat(100_000)))

        assertEquals(GraphQLTransportException.MAX_BODY_LENGTH, e.body.length)
    }

    @Test
    fun aSuccessStatusWithAnInvalidJsonBodyIsADecodeError() {
        val e = assertInstanceOf(GraphQLClientException::class.java, failureOfASessionCall(200, "{\"data\": nope}"))

        assertEquals("decode-error", e.code)
    }

    @Test
    fun aSuccessStatusWithAPlainTextBodyIsATransportFailure() {
        val e = assertInstanceOf(GraphQLTransportException::class.java, failureOfASessionCall(200, "OK"))

        assertEquals(200, e.status)
        assertEquals("OK", e.body)
    }

    @Test
    fun aGraphQLBodyOnAFailureStatusIsAResponse() {
        status = 502
        body = "{\"errors\":[{\"message\":\"upstream\"}]}"

        val response = client.executeBlocking<Map<String, Any?>>(GraphQLRequest.builder().document("{ a }").build())

        assertEquals(502, response.httpResponse()!!.code())
        assertEquals("upstream", response.errors()[0].message())
    }
}
