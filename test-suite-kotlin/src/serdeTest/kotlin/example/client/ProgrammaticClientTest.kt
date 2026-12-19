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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.serde.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.HexFormat
import java.util.concurrent.CopyOnWriteArrayList

class ProgrammaticClientTest {

    @Test
    fun programmaticClientsUseIndependentEndpointsAndSessionState() {
        LoopbackServer("first", "/api/v1/graphql").use { firstServer ->
            LoopbackServer("second", "/other/graphql").use { secondServer ->
                ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                    HttpClient.create(firstServer.endpoint().resolve("/").toURL()).use { borrowedTransport ->
                        val firstEndpoint = firstServer.endpoint()
                        val secondEndpoint = secondServer.endpoint()
                        assertNotEquals(firstEndpoint, secondEndpoint)
                        assertFalse(firstEndpoint.path == "/")
                        assertFalse(secondEndpoint.path == "/")

                        // tag::programmatic-client[]
                        val firstClient = GraphQLHttpClient.builder()
                            .endpoint(firstEndpoint)
                            .objectMapper(mapper)
                            .httpClient(borrowedTransport)
                            .sessionHeaders(mapOf("X-Client" to "programmatic", "X-Mode" to "default"))
                            .sessionClock(Clock.fixed(Instant.parse("2010-01-01T00:00:00Z"), ZoneOffset.UTC))
                            .build()
                        val secondClient = GraphQLHttpClient.builder()
                            .endpoint(secondEndpoint)
                            .objectMapper(mapper)
                            .sessionClock(Clock.fixed(Instant.parse("2010-01-01T00:00:00Z"), ZoneOffset.UTC))
                            .build()
                        val firstSession = firstClient.newSession(mapOf("x-mode" to "first", "X-Session" to "alpha"))
                        val secondSession = firstClient.newSession(mapOf("X-Session" to "beta"))
                        val otherEndpointSession = secondClient.newSession(mapOf("X-Session" to "other"))
                        // end::programmatic-client[]

                        try {
                            assertEquals("first", firstSession.executeBlocking(dynamicQuery("query Read { endpoint }"))
                                .dataOrThrow()["endpoint"])
                            assertEquals("first", secondSession.executeBlocking(
                                operation("Read", OperationType.QUERY, "query Read { endpoint }")
                            )
                                .dataOrThrow()["endpoint"])
                            assertEquals("first", secondSession.executeBlocking(
                                operation("ReadAgain", OperationType.QUERY, "query ReadAgain { endpoint }")
                            )
                                .dataOrThrow()["endpoint"])

                            assertEquals(
                                mapOf("changed" to true),
                                firstSession.executeBlocking(
                                    operation("Change", OperationType.MUTATION, "mutation Change { changed }")
                                ).dataOrThrow()
                            )
                            val partial = firstSession.executeBlocking(
                                operation("Partial", OperationType.QUERY, "query Partial { available }")
                            )
                            assertEquals(502, partial.httpResponse().code())
                            assertEquals("partial", partial.data()!!["available"])
                            assertEquals("field unavailable", partial.errors()[0].message())

                            assertEquals(
                                "second",
                                otherEndpointSession.executeBlocking(
                                    operation("Read", OperationType.QUERY, "query Read { endpoint }")
                                ).dataOrThrow()["endpoint"]
                            )
                            assertEquals(
                                "second",
                                otherEndpointSession.executeBlocking(
                                    operation("ReadAgain", OperationType.QUERY, "query ReadAgain { endpoint }")
                                ).dataOrThrow()["endpoint"]
                            )
                            assertEquals("/api/v1/graphql", firstServer.requests()[0].path)
                            assertEquals("/other/graphql", secondServer.requests()[0].path)
                            assertEquals(2, secondServer.requests().size)
                            assertNull(secondServer.requests()[0].cookie)
                            assertEquals("session=other", secondServer.requests()[1].cookie)

                            val firstRequests = firstServer.requests()
                            assertEquals("programmatic", firstRequests[0].client)
                            assertEquals("first", firstRequests[0].mode)
                            assertEquals("alpha", firstRequests[0].session)
                            assertEquals("default", firstRequests[1].mode)
                            assertEquals("beta", firstRequests[1].session)
                            assertNull(firstRequests[1].cookie)
                            assertEquals("session=beta", firstRequests[2].cookie)
                            assertEquals("session=alpha", firstRequests[3].cookie)
                            assertEquals("session=alpha", firstRequests[4].cookie)
                            assertEquals("alpha", firstSession.cookies[0].value())
                            assertEquals("beta", secondSession.cookies[0].value())
                            assertEquals(Instant.parse("2010-01-02T00:00:00Z"), firstSession.cookies[0].expires())
                            assertEquals(Instant.parse("2010-01-02T00:00:00Z"), secondSession.cookies[0].expires())
                            assertEquals("other", otherEndpointSession.cookies[0].value())

                            firstClient.close()
                            assertEquals(200, borrowedTransport.toBlocking()
                                .exchange(HttpRequest.GET<String>(firstEndpoint), String::class.java).status.code)
                        } finally {
                            // tag::programmatic-close[]
                            firstClient.close()
                            secondClient.close()
                            // end::programmatic-close[]
                        }
                    }
                }
            }
        }
    }

    @Test
    fun builderFailuresNameTheSettingWithExactMessages() {
        ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
            val missingEndpoint = assertThrows(IllegalStateException::class.java) {
                GraphQLHttpClient.builder().build()
            }
            assertEquals("The endpoint setting is required to build a GraphQLHttpClient", missingEndpoint.message)

            val missingMapper = assertThrows(IllegalStateException::class.java) {
                GraphQLHttpClient.builder().endpoint(URI.create("http://localhost/graphql")).build()
            }
            assertEquals("The objectMapper setting is required to build a GraphQLHttpClient", missingMapper.message)

            val relativeEndpoint = assertThrows(IllegalArgumentException::class.java) {
                GraphQLHttpClient.builder().endpoint(URI.create("/graphql")).objectMapper(mapper).build()
            }
            assertEquals(
                "The endpoint setting must be an absolute HTTP(S) URI with a host and no query or fragment",
                relativeEndpoint.message
            )
        }
    }

    @Test
    fun clientOwnsTheTransportThatItBuildsFromAConfiguration() {
        LoopbackServer("configured", "/graphql").use { server ->
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                val endpoint = server.endpoint()

                // tag::programmatic-configuration[]
                val configuration = DefaultHttpClientConfiguration()
                configuration.setReadTimeout(Duration.ofSeconds(5))
                configuration.setExceptionOnErrorStatus(false)
                configuration.setFollowRedirects(false)

                val client = GraphQLHttpClient.builder()
                    .endpoint(endpoint)
                    .objectMapper(mapper)
                    .httpClientConfiguration(configuration)
                    .build()
                // end::programmatic-configuration[]

                try {
                    assertEquals("configured", client.executeBlocking(dynamicQuery("query Read { endpoint }"))
                        .dataOrThrow()["endpoint"])
                    val partial = client.executeBlocking(operation("Partial", OperationType.QUERY, "query Partial { available }"))
                    assertEquals(502, partial.httpResponse().code())
                } finally {
                    client.close()
                }
            }
        }
    }

    @Test
    fun builderRejectsATransportTogetherWithAConfiguration() {
        ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
            HttpClient.create(URI.create("http://localhost/").toURL()).use { transport ->
                val both = assertThrows(IllegalStateException::class.java) {
                    GraphQLHttpClient.builder().endpoint(URI.create("http://localhost/graphql")).objectMapper(mapper)
                        .httpClient(transport).httpClientConfiguration(DefaultHttpClientConfiguration()).build()
                }
                assertTrue(both.message!!.startsWith("Set either httpClient or httpClientConfiguration"))
            }
        }
    }

    private fun dynamicQuery(document: String): GraphQLRequest<Map<String, Any>> =
        GraphQLRequest.builder().document(document).build()

    private fun operation(name: String, kind: OperationType, document: String): OperationDescriptor<Map<String, Any>, Map<String, Any>> =
        object : OperationDescriptor<Map<String, Any>, Map<String, Any>> {
            override fun getName(): String = name

            override fun getKind(): OperationType = kind

            override fun getDocument(): String = document

            override fun getHash(): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(document.toByteArray(StandardCharsets.UTF_8)))

            override fun getVariables(): Map<String, Any> = emptyMap()

            override fun getResultType(): Argument<Map<String, Any>> = Argument.mapOf(String::class.java, Any::class.java)

            override fun getRootField(): String? = null
        }

    private data class ObservedRequest(
        val path: String,
        val client: String?,
        val mode: String?,
        val session: String?,
        val cookie: String?
    )

    private class LoopbackServer(private val name: String, private val path: String) : AutoCloseable {
        private val server: HttpServer = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        private val requests = CopyOnWriteArrayList<ObservedRequest>()

        init {
            server.createContext(path, ::handle)
            server.start()
        }

        fun endpoint(): URI = URI.create("http://localhost:${server.address.port}$path")

        fun requests(): List<ObservedRequest> = requests.toList()

        private fun handle(exchange: HttpExchange) {
            try {
                val requestBody = String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8)
                val session = exchange.requestHeaders.getFirst("X-Session")
                requests.add(
                    ObservedRequest(
                        exchange.requestURI.path,
                        exchange.requestHeaders.getFirst("X-Client"),
                        exchange.requestHeaders.getFirst("X-Mode"),
                        session,
                        exchange.requestHeaders.getFirst("Cookie")
                    )
                )

                val (status, response) = when {
                    requestBody.contains("query Partial") -> 502 to "{\"data\":{\"available\":\"partial\"},\"errors\":[{\"message\":\"field unavailable\"}]}"
                    requestBody.contains("mutation Change") -> 200 to "{\"data\":{\"changed\":true}}"
                    else -> 200 to "{\"data\":{\"endpoint\":\"$name\"}}"
                }
                if (session != null) {
                    exchange.responseHeaders.add("Set-Cookie", "session=$session; Path=/; Expires=Sat, 02 Jan 2010 00:00:00 GMT")
                }
                val bytes = response.toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.set("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } finally {
                exchange.close()
            }
        }

        override fun close() {
            server.stop(0)
        }
    }
}
