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
import io.micronaut.graphql.tools.client.GraphQLError
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.InetSocketAddress

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StatusMatrixTest : TestPropertyProvider {

    private lateinit var server: HttpServer

    @Volatile
    private var status = 200

    @Volatile
    private var body = ""

    @Inject
    @GraphQLClient("matrix")
    lateinit var client: GraphQLHttpClient

    override fun getProperties(): Map<String, String> {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.responseHeaders.add("X-Probe", "status-$status")
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1L else bytes.size.toLong())
            if (bytes.isNotEmpty()) {
                exchange.responseBody.write(bytes)
            }
            exchange.close()
        }
        server.start()
        return mapOf(
            "micronaut.server.port" to "-1",
            "micronaut.http.services.matrix.read-timeout" to "30s",
            "micronaut.http.services.matrix.url" to "http://localhost:${server.address.port}"
        )
    }

    @AfterAll
    fun stop() {
        server.stop(0)
    }

    private fun isResponse(status: Int) = status in 200..299 || status in 400..599 && status != 404

    private fun call(answerStatus: Int, answerBody: String): GraphQLResponse<Map<String, Any>> {
        status = answerStatus
        body = answerBody
        return client.executeBlocking(GraphQLRequest.builder().document("{ a }").build())
    }

    @Test
    fun aGraphQLBodyIsAResponseOrATransportFailureByStatus() {
        for (s in STATUSES) {
            if (isResponse(s)) {
                val response = call(s, GRAPHQL)
                assertEquals(s, response.httpResponse().code(), "status $s")
                assertEquals("status-$s", response.httpResponse().headers.get("X-Probe"), "status $s")
                assertEquals(1, response.data()["a"], "status $s")
            } else {
                assertTransportFailure(s, GRAPHQL)
            }
        }
    }

    @Test
    fun aFailureWithNullDataIsAResponseOnEveryErrorStatusExceptNotFound() {
        // the body of an operation that timed out or was rejected when the server answers it with a 4xx or 5xx status
        val failure = "{\"errors\":[{\"message\":\"The operation did not finish.\",\"locations\":[]," +
            "\"extensions\":{\"code\":\"EXECUTION_TIMEOUT\",\"classification\":\"DataFetchingException\"}}],\"data\":null}"
        for (s in listOf(400, 408, 429, 500, 502, 503, 504)) {
            val response = call(s, failure)
            assertEquals(s, response.httpResponse().code(), "status $s")
            assertNull(response.data(), "status $s")
            assertEquals("EXECUTION_TIMEOUT", response.errors()[0].extensions()["code"], "status $s")
            assertThrows(GraphQLErrorsException::class.java, { response.dataOrThrow() }, "status $s")
        }
        assertTransportFailure(404, failure)
    }

    @Test
    fun aBodyThatIsNotGraphQLIsATransportFailureOnEveryStatus() {
        for (s in STATUSES) {
            for (raw in NOT_GRAPHQL) {
                assertTransportFailure(s, raw)
            }
        }
    }

    @Test
    fun aLongBodyIsCutToTheBoundOnEveryStatus() {
        val raw = "x".repeat(100_000)
        for (s in STATUSES) {
            assertEquals(GraphQLTransportException.MAX_BODY_LENGTH, assertTransportFailure(s, raw).body.length, "status $s")
        }
    }

    @Test
    fun errorEntriesExposeJavaBeanGetters() {
        val json = """
            {"errors":[{"message":"Unavailable","locations":[{"line":2,"column":3}],"path":["a",1],
            "extensions":{"code":"UNAVAILABLE"}},{}]}
        """.trimIndent()
        val response = call(200, json)
        val error = response.getErrors()!![0]

        assertEquals("Unavailable", error.getMessage())
        assertEquals(listOf(GraphQLError.Location(2, 3)), error.getLocations())
        assertEquals(2, error.getLocations()[0].getLine())
        assertEquals(3, error.getLocations()[0].getColumn())
        assertEquals(listOf("a", 1), error.getPath())
        assertEquals(mapOf("code" to "UNAVAILABLE"), error.getExtensions())
        assertEquals(error.getMessage(), error.message)
        assertEquals(error.getLocations(), error.locations)
        assertEquals(error.getPath(), error.path)
        assertEquals(error.getExtensions(), error.extensions)
        assertEquals(2, error.locations[0].line)
        assertEquals(3, error.locations[0].column)

        val empty = response.getErrors()!![1]
        assertEquals("", empty.getMessage())
        assertEquals(emptyList<GraphQLError.Location>(), empty.getLocations())
        assertEquals(emptyList<Any>(), empty.getPath())
        assertEquals(emptyMap<String, Any>(), empty.getExtensions())

        assertArrayEquals(json.toByteArray(), response.httpResponse().getBody(ByteArray::class.java).orElseThrow())
    }

    @Test

    fun aRedirectWithoutALocationHasNoStatusOnTheCoreFloor() {

        assumeTrue(JDK_ON_CORE_FLOOR, "only the JDK transport on Micronaut core 4.10.16 follows redirects in the JDK")

        val e = assertThrows(GraphQLTransportException::class.java) { call(302, GRAPHQL) }

        assertEquals(GraphQLTransportException.NO_STATUS, e.status)

        assertTrue(e.message!!.contains("Invalid redirection"), e.message)

    }


    private fun assertTransportFailure(s: Int, raw: String): GraphQLTransportException {
        val e = assertThrows(GraphQLTransportException::class.java, { call(s, raw) }, "status $s")
        assertEquals(s, e.status)
        assertEquals("status-$s", e.headers.get("X-Probe"), "status $s")
        assertEquals(raw.take(GraphQLTransportException.MAX_BODY_LENGTH), e.body, "status $s")
        return e
    }

    companion object {
        // On Micronaut core 4.10.16 the JDK HTTP client lets the JDK follow redirects: a 302 without a Location header fails inside the JDK
        // before the library sees a status. The floor runs (graphql.test.core-floor) leave 302 out and
        // aRedirectWithoutALocationHasNoStatusOnTheCoreFloor states that case.
        private val JDK_ON_CORE_FLOOR = System.getProperty("graphql.test.http-client") == "jdk" &&
            java.lang.Boolean.getBoolean("graphql.test.core-floor")
        private val STATUSES = listOf(200, 299, 300, 302, 400, 401, 403, 404, 405, 429, 500, 502, 503)
            .filterNot { JDK_ON_CORE_FLOOR && it == 302 }
        private const val GRAPHQL = "{\"data\":{\"a\":1}}"
        private val NOT_GRAPHQL = listOf("{\"message\":\"Not GraphQL\"}", "<html>oops</html>", "Bad Gateway", "")
    }
}
