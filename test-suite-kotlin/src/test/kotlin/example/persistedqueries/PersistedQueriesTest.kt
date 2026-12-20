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
package example.persistedqueries

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.uri.UriBuilder
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient as JdkHttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// Runs on the JVM and as a native binary (nativeTest): automatic persisted queries over POST and over GET with a hash and no
// query, an allow-list from a file and from a store bean of the application, and the same allow-list on both WebSocket protocols,
// where a hash travels without a query member (#1839).
class PersistedQueriesTest {

    private val query = "{ persistedHello }"
    private val hash = "29be089d0cfd58a9272f0238f0291483cf579fb0271a535a173fdf64787e9f41"
    private val extensions = "{\"persistedQuery\":{\"version\":1,\"sha256Hash\":\"$hash\"}}"

    private fun start(mode: String, location: String?, vararg environments: String): EmbeddedServer =
        start(mutableMapOf(), mode, location, *environments)

    private fun start(properties: MutableMap<String, Any>, mode: String, location: String?, vararg environments: String): EmbeddedServer {
        properties["micronaut.server.port"] = -1
        properties.putIfAbsent("graphql.graphql-ws.enabled", true)
        properties["micronaut.graphql.tools.persisted-queries.mode"] = mode
        if (location != null) {
            properties["micronaut.graphql.tools.persisted-queries.location"] = location
        }
        return ApplicationContext.run(EmbeddedServer::class.java, properties, *environments)
    }

    private fun post(client: HttpClient, body: String): String =
        client.toBlocking().retrieve(HttpRequest.POST("/graphql", body).contentType(MediaType.APPLICATION_JSON), String::class.java)

    @Test
    fun `a client registers a query once and then sends its hash only`() {
        start("apq", null, PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val unknown = post(client, "{\"extensions\":$extensions}")
                assertTrue(unknown.contains("PERSISTED_QUERY_NOT_FOUND"), unknown)
                assertFalse(unknown.contains("\"data\""), unknown)

                val registered = post(client, "{\"query\":\"$query\",\"extensions\":$extensions}")
                assertTrue(registered.contains("\"persistedHello\":\"world\""), registered)

                val byHash = post(client, "{\"extensions\":$extensions}")
                assertTrue(byHash.contains("\"persistedHello\":\"world\""), byHash)

                val mismatch = post(client, "{\"query\":\"{ persistedHello __typename }\",\"extensions\":$extensions}")
                assertTrue(mismatch.contains("PERSISTED_QUERY_HASH_MISMATCH"), mismatch)
            }
        }
    }

    @Test
    fun `a GET with the hash and no query reads the store`() {
        start("apq", null, PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val uri = UriBuilder.of("/graphql").queryParam("extensions", extensions).build().toString()
                val unknown = client.toBlocking().retrieve(HttpRequest.GET<Any>(uri), String::class.java)
                assertTrue(unknown.contains("PERSISTED_QUERY_NOT_FOUND"), unknown)

                post(client, "{\"query\":\"$query\",\"extensions\":$extensions}")
                val served = client.toBlocking().retrieve(HttpRequest.GET<Any>(uri), String::class.java)
                assertTrue(served.contains("\"persistedHello\":\"world\""), served)
            }
        }
    }

    @Test
    fun `an allow-list from a file runs only its queries`() {
        start("allow-list", "classpath:persisted/allowed.json", PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val known = post(client, "{\"extensions\":$extensions}")
                assertTrue(known.contains("\"persistedHello\":\"world\""), known)

                val text = post(client, "{\"query\":\"{ persistedHello __typename }\"}")
                assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text)
                assertFalse(text.contains("world"), text)
            }
        }
    }

    @Test
    fun `an allow-list from a store bean runs only its queries`() {
        start("allow-list", null, PERSISTED_QUERIES_ENVIRONMENT, PERSISTED_QUERIES_STORE_ENVIRONMENT).use { server ->
            server.applicationContext.createBean(HttpClient::class.java, server.url).use { client ->
                val known = post(client, "{\"extensions\":$extensions}")
                assertTrue(known.contains("\"persistedHello\":\"world\""), known)

                val unknown = post(client, "{\"query\":\"$query\"}")
                assertTrue(unknown.contains("PERSISTED_QUERY_NOT_ALLOWED"), unknown)
            }
        }
    }

    @Test
    fun `an allow-list judges a graphql-transport-ws operation`() {
        start("allow-list", "classpath:persisted/allowed.json", PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            val known = operation(server, "graphql-transport-ws", "subscribe", "{\"extensions\":$extensions}")
            assertTrue(known.contains("\"persistedHello\":\"world\""), known)

            val text = operation(server, "graphql-transport-ws", "subscribe", "{\"query\":\"$query\"}")
            assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text)
        }
    }

    @Test
    fun `an allow-list judges an Apollo start operation that carries the hash alone`() {
        // both protocols serve one path, so the Apollo one runs alone
        val properties = mutableMapOf<String, Any>("graphql.graphql-apollo-ws.enabled" to true, "graphql.graphql-ws.enabled" to false)
        start(properties, "allow-list", "classpath:persisted/allowed.json", PERSISTED_QUERIES_ENVIRONMENT).use { server ->
            val hashOnly = operation(server, "graphql-ws", "start", "{\"extensions\":$extensions}")
            assertTrue(hashOnly.contains("\"persistedHello\":\"world\""), hashOnly)

            val empty = operation(server, "graphql-ws", "start", "{\"query\":\"\",\"extensions\":$extensions}")
            assertTrue(empty.contains("\"persistedHello\":\"world\""), empty)

            val text = operation(server, "graphql-ws", "start", "{\"query\":\"$query\"}")
            assertTrue(text.contains("PERSISTED_QUERY_NOT_ALLOWED"), text)
        }
    }

    private val result = Regex("\"type\"\\s*:\\s*\"(next|data|error)\"")

    /** Opens a connection, sends one operation with the given payload, and returns the first result or error message of it. */
    private fun operation(server: EmbeddedServer, subprotocol: String, startType: String, payload: String): String {
        val received = LinkedBlockingQueue<String>()
        val listener = object : WebSocket.Listener {
            private val buffer = StringBuilder()

            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                buffer.append(data)
                if (last) {
                    received.add(buffer.toString())
                    buffer.setLength(0)
                }
                webSocket.request(1)
                return null
            }

            override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
                received.add("closed $statusCode $reason")
                return null
            }
        }
        val http = JdkHttpClient.newHttpClient()
        val socket = http.newWebSocketBuilder().subprotocols(subprotocol)
            .buildAsync(URI.create("ws://${server.host}:${server.port}/graphql-ws"), listener)
            .get(10, TimeUnit.SECONDS)
        try {
            socket.sendText("{\"type\":\"connection_init\"}", true).get(10, TimeUnit.SECONDS)
            socket.sendText("{\"id\":\"1\",\"type\":\"$startType\",\"payload\":$payload}", true).get(10, TimeUnit.SECONDS)
            while (true) {
                val text = received.poll(10, TimeUnit.SECONDS)
                assertTrue(text != null, "no result or error message within 10 seconds")
                assertFalse(text!!.startsWith("closed"), "$text after $payload")
                if (result.containsMatchIn(text) && text.contains("\"id\":\"1\"")) {
                    return text
                }
            }
        } finally {
            try {
                socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(10, TimeUnit.SECONDS)
            } catch (ignored: ExecutionException) {
                // the server may have closed the connection already
            } finally {
                http.close()
            }
        }
    }
}
