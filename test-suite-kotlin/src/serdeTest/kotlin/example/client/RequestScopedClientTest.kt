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
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.serde.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A header and a cookie that one call sets reach the explicit endpoint on that call only, and never change the session or another session.
 */
class RequestScopedClientTest {

    @Test
    fun aRequestScopedHeaderAndCookieApplyToOneCallOfAnExplicitEndpointOnly() {
        val seen = CopyOnWriteArrayList<List<String?>>()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/explicit/graphql") { exchange ->
            exchange.requestBody.readAllBytes()
            seen.add(
                listOf(
                    exchange.requestURI.path, exchange.requestHeaders.getFirst("X-Session"),
                    exchange.requestHeaders.getFirst("X-Request"), exchange.requestHeaders.getFirst("Cookie")
                )
            )
            val body = "{\"data\":{\"ok\":true}}".toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.write(body)
            exchange.close()
        }
        server.start()
        try {
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                GraphQLHttpClient.builder()
                    .endpoint(URI.create("http://localhost:${server.address.port}/explicit/graphql"))
                    .objectMapper(mapper)
                    .build().use { client ->
                        val alpha = client.newSession(mapOf("X-Session" to "alpha"), listOf(GraphQLSession.Cookie.of("sid", "alpha")))
                        val beta = client.newSession(mapOf("X-Session" to "beta"), listOf(GraphQLSession.Cookie.of("sid", "beta")))
                        val request = GraphQLRequest.builder().document("{ ok }").build()

                        alpha.executeBlocking(request) { http ->
                            http.headers.set("X-Request", "once")
                            http.headers.set("X-Session", "override")
                            http.headers.set("Cookie", "sid=override")
                        }
                        alpha.executeBlocking(request)
                        beta.executeBlocking(request)

                        assertEquals(listOf("/explicit/graphql", "override", "once", "sid=override"), seen[0])
                        assertEquals(listOf("/explicit/graphql", "alpha", null, "sid=alpha"), seen[1])
                        assertEquals(listOf("/explicit/graphql", "beta", null, "sid=beta"), seen[2])
                        assertNull(seen[1][2])
                        assertEquals("alpha", alpha.cookies[0].value())
                    }
            }
        } finally {
            server.stop(0)
        }
    }
}
