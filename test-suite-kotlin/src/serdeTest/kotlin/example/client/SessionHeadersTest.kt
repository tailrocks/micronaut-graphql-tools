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
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.InetSocketAddress
import java.util.Locale

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SessionHeadersTest : TestPropertyProvider {

    private lateinit var server: HttpServer

    @Volatile
    private var received: Map<String, String> = emptyMap()

    @Inject
    @GraphQLClient("session-headers")
    lateinit var client: GraphQLHttpClient

    override fun getProperties(): Map<String, String> {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            received = exchange.requestHeaders.entries.associate { (name, values) -> name.lowercase(Locale.ROOT) to values[0] }
            val bytes = "{\"data\":{\"a\":1}}".toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        return mapOf("micronaut.server.port" to "-1", "micronaut.http.services.session-headers.url" to "http://localhost:${server.address.port}")
    }

    @AfterAll
    fun stop() {
        server.stop(0)
    }

    private fun sentBy(session: GraphQLSession): Map<String, String> {
        session.executeBlocking<Map<String, Any?>>(GraphQLRequest.builder().document("{ a }").build())
        return received
    }

    @Test
    fun aLiveSessionChangesItsHeadersAndTheNextCallSendsThem() {
        // tag::session-headers[]
        val session = client.newSession(mapOf("X-Tenant" to "books"))

        session.setHeader("Authorization", "Bearer login-token") // for example the token that a login returned
        session.setHeader("X-Tenant", "films")                   // replaces the header of the same name
        val sent = sentBy(session)                               // a call that sends both headers

        session.setHeader("Authorization", null)                 // null removes a header
        val headers = session.headers                            // a snapshot of what the next call sends: {X-Tenant=films}
        // end::session-headers[]

        assertEquals("Bearer login-token", sent["authorization"])
        assertEquals("films", sent["x-tenant"])
        assertEquals(mapOf("X-Tenant" to "films"), headers)
        assertNull(sentBy(session)["authorization"])
        assertEquals("books", sentBy(client.newSession(mapOf("X-Tenant" to "books")))["x-tenant"])
    }

    @Test
    fun theCookieHeaderIsTheOneThatTheNextCallSends() {
        val session = client.newSession()
        assertNull(session.cookieHeader())

        // tag::cookie-header[]
        session.addCookie(GraphQLSession.Cookie.of("sid", "abc"))
        session.addCookie(GraphQLSession.Cookie.of("scoped", "1", "/graphql"))
        session.addCookie(GraphQLSession.Cookie.of("elsewhere", "2", "/other"))

        val cookie = session.cookieHeader() // the cookies that match the endpoint, longest path first: scoped=1; sid=abc
        // end::cookie-header[]

        assertEquals("scoped=1; sid=abc", cookie)
        assertEquals(cookie, sentBy(session)["cookie"])
    }

    @Test
    fun aHeaderThatARequestCannotCarryIsRefusedAndChangesNothing() {
        val session = client.newSession(mapOf("X-Tenant" to "books"))

        assertThrows(IllegalArgumentException::class.java) { session.setHeader("X Tenant", "films") }
        assertThrows(IllegalArgumentException::class.java) { session.setHeader("Content-Type", "text/plain") }
        assertThrows(IllegalArgumentException::class.java) { session.setHeader("Cookie", "sid=abc") }
        assertThrows(IllegalArgumentException::class.java) { session.setHeader("X-Tenant", "films\r\nX-Injected: 1") }

        assertEquals(mapOf("X-Tenant" to "books"), session.headers)
    }
}
