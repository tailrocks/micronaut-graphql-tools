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
import io.micronaut.serde.ObjectMapper
import io.opentelemetry.api.baggage.Baggage
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

class TracePropagationTest {

    @Test
    fun aBuilderClientJoinsTheTraceOfItsCallerWhenItIsAskedTo() {
        val received = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.createContext("/graphql") { exchange -> answer(exchange, received) }
        server.start()
        try {
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                val endpoint = URI.create("http://localhost:${server.address.port}/graphql")

                // tag::trace-propagation[]
                val client = GraphQLHttpClient.builder()
                    .endpoint(endpoint)
                    .objectMapper(mapper)
                    // traceparent, and tracestate when the current span has one
                    .propagateTraceContext(true)
                    // the baggage of the caller, which is a separate decision: send it only to a server that may see all of it
                    .propagateBaggage(true)
                    .build()
                // end::trace-propagation[]

                try {
                    val request = GraphQLRequest.builder().document("query Lookup { a }").build()
                    val caller = SpanContext.create(TRACE_ID, SPAN_ID, TraceFlags.getSampled(), TraceState.getDefault())
                    Span.wrap(caller).makeCurrent().use {
                        Baggage.builder().put("tenant", "books").build().makeCurrent().use {
                            client.executeBlocking<Map<String, Any?>>(request)
                        }
                    }
                    // no current span and no baggage: the client starts no trace of its own
                    client.executeBlocking<Map<String, Any?>>(request)

                    assertEquals(
                        listOf("traceparent=00-$TRACE_ID-$SPAN_ID-01 baggage=tenant=books", "traceparent=null baggage=null"),
                        received
                    )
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
            it.requestBody.readAllBytes()
            received.add("traceparent=${it.requestHeaders.getFirst("traceparent")} baggage=${it.requestHeaders.getFirst("baggage")}")
            val bytes = "{\"data\":{\"a\":1}}".toByteArray(Charsets.UTF_8)
            it.responseHeaders.set("Content-Type", "application/json")
            it.sendResponseHeaders(200, bytes.size.toLong())
            it.responseBody.write(bytes)
        }
    }

    private companion object {
        const val TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736"
        const val SPAN_ID = "00f067aa0ba902b7"
    }
}
