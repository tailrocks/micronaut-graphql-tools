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
package example.hooks

import io.micronaut.context.ApplicationContext
import io.micronaut.http.HttpRequest
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.multipart.MultipartBody
import io.micronaut.runtime.server.EmbeddedServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Runs on the JVM and as a native binary (nativeTest): the hooks for server code.
class ServerHooksTest {

    private lateinit var server: EmbeddedServer

    @BeforeEach
    fun start() {
        Hooks.transports.clear()
        Hooks.uploadRoutes.clear()
        Hooks.held = CompletableFuture()
        Hooks.heldStarted = CountDownLatch(1)
        Hooks.childCalled = CountDownLatch(1)
        server = ApplicationContext.run(
            EmbeddedServer::class.java,
            mapOf<String, Any>("micronaut.graphql.tools.http.cancel-on-disconnect" to false),
            SERVER_HOOKS
        )
    }

    @AfterEach
    fun stop() {
        server.applicationContext.close()
    }

    @Test
    fun theContextHooksAndTheUploadMarkReachServerCode() {
        HttpClient.create(server.url).use { client ->
            val plain = client.toBlocking().retrieve(HttpRequest.POST("/graphql", "{\"query\":\"{ hookUser }\"}"))
            val upload = MultipartBody.builder()
                .addPart("operations", "{\"query\":\"{ hookUser }\"}")
                .addPart("map", "{}")
                .build()
            val multipart = client.toBlocking().retrieve(
                HttpRequest.POST("/graphql", upload).contentType(MediaType.MULTIPART_FORM_DATA_TYPE)
            )

            assertTrue(plain.contains("\"hookUser\":\"user-1\""), plain)
            assertTrue(multipart.contains("\"hookUser\":\"user-1\""), multipart)
            assertEquals(listOf("HTTP", "HTTP"), Hooks.transports)
            assertEquals(listOf(false, true), Hooks.uploadRoutes)
        }
    }

    @Test
    fun aRequestWhoseClientLeftRunsToItsEndWhenCancellationIsOff() {
        val body = "{\"query\":\"{ hookHeld { child } }\"}".toByteArray()
        Socket(server.host, server.port).use { socket ->
            val head = "POST /graphql HTTP/1.1\r\nHost: ${server.host}\r\nContent-Type: application/json\r\n" +
                "Content-Length: ${body.size}\r\n\r\n"
            socket.getOutputStream().write(head.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().write(body)
            socket.getOutputStream().flush()
            assertTrue(Hooks.heldStarted.await(10, TimeUnit.SECONDS))
        }
        // the server notices the closed connection before the field has its value
        TimeUnit.MILLISECONDS.sleep(500)
        Hooks.held.complete(HookNode())

        assertTrue(Hooks.childCalled.await(10, TimeUnit.SECONDS))
    }
}
