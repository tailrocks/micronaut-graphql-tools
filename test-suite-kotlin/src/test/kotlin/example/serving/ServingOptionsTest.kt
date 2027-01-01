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
package example.serving

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private const val QUERY = "{\"query\":\"{ servingHello }\"}"

// Runs on the JVM and as a native binary (nativeTest): the opt-ins for serving requests.
class ServingOptionsTest {

    private lateinit var server: EmbeddedServer

    private fun settings(idleTimeout: String): Map<String, Any> = mapOf(
        "micronaut.graphql.tools.http.require-json-content-type" to true,
        "micronaut.graphql.tools.http.check-idle-timeout" to true,
        "micronaut.graphql.tools.execution.timeout" to "30s",
        "micronaut.server.idle-timeout" to idleTimeout,
        "micronaut.graphql.tools.upload.check-origin" to true,
        // the server's own refusal of foreign pages on localhost is not what is tested
        "micronaut.server.cors.localhost-pass-through" to true,
        "graphql.graphql-ws.enabled" to true,
        "micronaut.graphql.tools.graphql-ws.subscriptions-only" to true,
        "micronaut.graphql.tools.protection.document-cache-max-characters" to 100_000,
        "micronaut.graphql.tools.protection.max-depth" to 50,
        "micronaut.graphql.tools.execution.data-loader-dispatch-fallback" to "50ms",
        "micronaut.graphql.tools.execution.data-loader-dispatch-fallback-after-resolvers" to true,
        "micronaut.metrics.binders.graphql.query-cost.enabled" to true,
    )

    @BeforeEach
    fun start() {
        server = ApplicationContext.run(EmbeddedServer::class.java, settings("60s"), SERVING_OPTIONS)
    }

    @AfterEach
    fun stop() {
        server.applicationContext.close()
    }

    private fun post(contentType: String, body: String, origin: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(server.uri.resolve("/graphql"))
            .header("Content-Type", contentType)
            .POST(HttpRequest.BodyPublishers.ofString(body))
        if (origin != null) {
            request.header("Origin", origin)
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    @Test
    fun onlyJsonIsServedAndItsCostIsMeasured() {
        assertEquals(415, post("text/plain", QUERY).statusCode())
        val answer = post("application/json", QUERY)

        assertTrue(answer.body().contains("\"servingHello\":\"hello\""), answer.body())
        val meters = server.applicationContext.getBean(SimpleMeterRegistry::class.java)
        assertEquals(1L, meters.get("graphql.query.depth").summary().count())
    }

    @Test
    fun anUploadOfAForeignPageIsRefused() {
        val body = "--b\r\nContent-Disposition: form-data; name=\"operations\"\r\n\r\n$QUERY" +
            "\r\n--b\r\nContent-Disposition: form-data; name=\"map\"\r\n\r\n{}\r\n--b--\r\n"

        assertEquals(403, post("multipart/form-data; boundary=b", body, "https://other.example").statusCode())
        assertEquals(200, post("multipart/form-data; boundary=b", body, "http://${server.uri.authority}").statusCode())
    }

    @Test
    fun aQueryOverAWebSocketIsRefused() {
        val received = LinkedBlockingQueue<String>()
        val listener = object : WebSocket.Listener {
            private val message = StringBuilder()

            override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                message.append(data)
                if (last) {
                    received.add(message.toString())
                    message.setLength(0)
                }
                webSocket.request(1)
                return null
            }
        }
        val socket = HttpClient.newHttpClient().newWebSocketBuilder()
            .subprotocols("graphql-transport-ws")
            .buildAsync(URI.create("ws://${server.host}:${server.port}/graphql-ws"), listener)
            .get(10, TimeUnit.SECONDS)
        try {
            socket.sendText("{\"type\":\"connection_init\"}", true).get(10, TimeUnit.SECONDS)
            val acknowledged = received.poll(10, TimeUnit.SECONDS)
            assertTrue(acknowledged.toString().contains("connection_ack"), acknowledged)
            socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":$QUERY}", true).get(10, TimeUnit.SECONDS)
            val answer = received.poll(10, TimeUnit.SECONDS)
            assertTrue(answer.toString().contains("Only subscriptions are served over WebSocket."), answer)
        } finally {
            socket.abort()
        }
    }

    @Test
    fun anIdleTimeoutThatIsNotAboveTheExecutionTimeoutFailsTheStart() {
        assertThrows(RuntimeException::class.java) {
            ApplicationContext.run(EmbeddedServer::class.java, settings("30s"), SERVING_OPTIONS).close()
        }
    }
}
