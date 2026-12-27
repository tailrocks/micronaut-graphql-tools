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

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SeededSessionTest : TestPropertyProvider {

    private lateinit var server: HttpServer

    @Volatile
    private var received: String? = null

    @Volatile
    private var setCookie: String? = null

    @Inject
    @GraphQLClient("seeded")
    lateinit var client: GraphQLHttpClient

    override fun getProperties(): Map<String, String> {
        server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/") { exchange ->
            received = exchange.requestHeaders.getFirst("Cookie")
            val bytes = "{\"data\":{\"a\":1}}".toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            setCookie?.let { exchange.responseHeaders.add("Set-Cookie", it) }
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        return mapOf("micronaut.server.port" to "-1", "micronaut.http.services.seeded.url" to "http://localhost:${server.address.port}")
    }

    @AfterAll
    fun stop() {
        server.stop(0)
    }

    private fun cookieSentBy(session: GraphQLSession): String? {
        session.executeBlocking<Map<String, Any?>>(GraphQLRequest.builder().document("{ a }").build())
        return received
    }

    @Test
    fun seededCookiesAreSentOnTheFirstCallAndAResponseCookieOverridesOne() {
        setCookie = null
        // tag::seed[]
        val session = client.newSession(
            mapOf("X-Tenant" to "books"),
            listOf(GraphQLSession.Cookie.of("sid", "seeded"), GraphQLSession.Cookie.of("scoped", "1", "/graphql"))
        )

        assertEquals("scoped=1; sid=seeded", cookieSentBy(session))
        // end::seed[]

        setCookie = "sid=fresh; Path=/"
        cookieSentBy(session)
        setCookie = null
        assertEquals("scoped=1; sid=fresh", cookieSentBy(session))
    }

    @Test
    fun sessionsSeededDifferentlyDoNotSeeEachOthersCookies() {
        setCookie = null
        val first = client.newSession(listOf(GraphQLSession.Cookie.of("sid", "one")))
        val second = client.newSession(listOf(GraphQLSession.Cookie.of("sid", "two")))

        assertEquals("sid=one", cookieSentBy(first))
        assertEquals("sid=two", cookieSentBy(second))
        assertNull(cookieSentBy(client.newSession()))
        assertNull(cookieSentBy(first.newSession()))
    }

    @Test
    fun anInvalidSeededCookieIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { client.newSession(listOf(GraphQLSession.Cookie.of("a b", "v"))) }
        assertThrows(IllegalArgumentException::class.java) { client.newSession(listOf(GraphQLSession.Cookie.of("a", "x;y"))) }
    }

    @Test
    fun aLiveSessionAddsAndRemovesSingleCookies() {
        setCookie = null
        val session = client.newSession(listOf(GraphQLSession.Cookie.of("sid", "one"), GraphQLSession.Cookie.of("consent", "yes")))
        assertEquals("sid=one; consent=yes", cookieSentBy(session))

        // tag::mutate[]
        session.addCookie(GraphQLSession.Cookie.of("sid", "two"))
        session.removeCookie("consent")

        assertEquals("sid=two", cookieSentBy(session))
        // end::mutate[]

        session.addCookie(GraphQLSession.Cookie.of("scoped", "1", "/graphql"))
        session.addCookie(GraphQLSession.Cookie.of("scoped", "2", "/other"))
        session.removeCookie("scoped", "/other")
        session.removeCookie("absent")
        assertEquals("scoped=1; sid=two", cookieSentBy(session))
        assertNull(cookieSentBy(client.newSession()))
    }

    @Test
    fun anInvalidAddedCookieIsRejectedAndChangesNothing() {
        setCookie = null
        val session = client.newSession(listOf(GraphQLSession.Cookie.of("sid", "one")))

        assertThrows(IllegalArgumentException::class.java) { session.addCookie(GraphQLSession.Cookie.of("a b", "v")) }
        assertThrows(IllegalArgumentException::class.java) { session.addCookie(GraphQLSession.Cookie.of("a", "v", "relative")) }
        assertEquals("sid=one", cookieSentBy(session))
    }
}
