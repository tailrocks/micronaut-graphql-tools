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
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome
import io.micronaut.http.HttpHeaders
import io.micronaut.serde.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

class ClientWideSettingsTest {

    @Test
    fun aBuilderClientSendsItsSettingsOnEveryCallAndObservesEachOne() {
        val received = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/graphql") { exchange -> answer(exchange, received) }
        server.start()
        try {
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                val endpoint = URI.create("http://localhost:${server.address.port}/graphql")

                // tag::client-wide-settings[]
                val events = CopyOnWriteArrayList<String>()
                val durations = CopyOnWriteArrayList<Long>()
                val client = GraphQLHttpClient.builder()
                    .endpoint(endpoint)
                    .objectMapper(mapper)
                    .header("X-Tenant", "books")
                    .requestCustomizer { http -> http.headers.set("Authorization", "Bearer client-token") }
                    .observer(object : GraphQLClientObserver {
                        // the token carries the start time to end
                        override fun start(operationName: String?, operationType: OperationType): Any = System.nanoTime()

                        override fun responseReceived(token: Any, status: Int, headers: HttpHeaders) {
                            events.add("$status retry-after=${headers.get("Retry-After")}")
                        }

                        override fun end(token: Any, operationName: String?, operationType: OperationType, outcome: GraphQLClientOutcome) {
                            durations.add(System.nanoTime() - (token as Long))
                            events.add("$operationName $outcome")
                        }
                    })
                    .build()
                // end::client-wide-settings[]

                try {
                    client.executeBlocking<Map<String, Any?>>(
                        GraphQLRequest.builder().document("query Lookup { a }").operationName("Lookup").build()
                    )
                    val session = client.newSession(mapOf("X-Tenant" to "session"))
                    session.executeBlocking<Map<String, Any?>>(
                        GraphQLRequest.builder().document("query Busy { a }").operationName("Busy").build()
                    ) { http -> http.headers.set("Authorization", "Bearer call-token") }

                    assertEquals(listOf("books bearer=client-token", "session bearer=call-token"), received)
                    assertEquals(listOf("200 retry-after=null", "Lookup SUCCESS", "503 retry-after=7", "Busy ERROR"), events)
                    assertEquals(2, durations.size)
                    assertTrue(durations.all { it >= 0 })
                } finally {
                    client.close()
                }
            }
        } finally {
            server.stop(0)
        }
    }

    private fun answer(exchange: HttpExchange, received: MutableList<String>) {
        exchange.use {
            val body = String(it.requestBody.readAllBytes(), Charsets.UTF_8)
            received.add("${it.requestHeaders.getFirst("X-Tenant")} bearer=${it.requestHeaders.getFirst("Authorization").removePrefix("Bearer ")}")
            val busy = body.contains("query Busy")
            val bytes = (if (busy) "{\"errors\":[{\"message\":\"busy\"}]}" else "{\"data\":{\"a\":1}}").toByteArray(Charsets.UTF_8)
            it.responseHeaders.set("Content-Type", "application/json")
            if (busy) {
                it.responseHeaders.set("Retry-After", "7")
            }
            it.sendResponseHeaders(if (busy) 503 else 200, bytes.size.toLong())
            it.responseBody.write(bytes)
        }
    }
}
