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

import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.testing.GraphQLStubServer
import io.micronaut.graphql.tools.client.testing.Reply
import io.micronaut.graphql.tools.client.testing.RequestMatcher
import io.micronaut.graphql.tools.client.testing.WireAssertions
import io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension
import io.micronaut.serde.ObjectMapper
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.time.Duration

class StubServerClientTest {

    companion object {
        private val mapper: ObjectMapper.CloseableObjectMapper =
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client")

        private const val ORDER = "{\"order\":{\"id\":\"1\"}}"

        // tag::stub-junit[]
        @JvmField
        @RegisterExtension
        val stub: GraphQLStubExtension = GraphQLStubExtension.forEndpoint("/graphql")
        // end::stub-junit[]

        @AfterAll
        @JvmStatic
        fun closeTheMapper() {
            mapper.close()
        }

        private fun getOrder(id: String): GraphQLRequest<Map<String, Any?>> = GraphQLRequest.builder()
            .document("query GetOrder(\$id: ID!) { order(id: \$id) { id } }")
            .operationName("GetOrder")
            .variable("id", id)
            .build()

        private fun cancelOrder(id: String): GraphQLRequest<Map<String, Any?>> = GraphQLRequest.builder()
            .document("mutation CancelOrder(\$id: ID!) { cancelOrder(id: \$id) { id } }")
            .operationName("CancelOrder")
            .variable("id", id)
            .build()
    }

    @Test
    fun startsAStubAndPointsTheClientAtIt() {
        // tag::stub-start[]
        GraphQLStubServer.start("/graphql", Reply.data(ORDER)).use { server ->
            GraphQLHttpClient.builder()
                .endpoint(server.endpoint)
                .objectMapper(mapper)
                .build().use { client ->
                    val response = client.executeBlocking(getOrder("1"))

                    assertEquals(mapOf("order" to mapOf("id" to "1")), response.dataOrThrow())
                }
        }
        // end::stub-start[]
    }

    @Test
    fun answersByOperation() {
        GraphQLStubServer.start("/graphql").use { server ->
            GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build().use { client ->
                // tag::stub-operation[]
                server.on(RequestMatcher.operation("GetOrder")).thenData(ORDER)
                server.on(RequestMatcher.operation("CancelOrder")).thenReply(Reply.error("the order has shipped"))

                assertEquals(mapOf("order" to mapOf("id" to "1")), client.executeBlocking(getOrder("1")).dataOrThrow())
                assertEquals("the order has shipped", client.executeBlocking(cancelOrder("1")).errors()[0].message())
                // end::stub-operation[]
            }
        }
    }

    @Test
    fun repliesInOrderForARetry() {
        GraphQLStubServer.start("/graphql").use { server ->
            GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build().use { client ->
                // tag::stub-sequence[]
                server.on(RequestMatcher.any()).thenReplyInOrder(
                    Reply.status(503).withHeader("Retry-After", "0"),
                    Reply.data(ORDER),
                )

                val busy = assertThrows(GraphQLTransportException::class.java) { client.executeBlocking(getOrder("1")) }
                assertEquals(503, busy.status)
                assertEquals(mapOf("order" to mapOf("id" to "1")), client.executeBlocking(getOrder("1")).dataOrThrow())
                assertEquals(2, server.requests.size)
                // end::stub-sequence[]
            }
        }
    }

    @Test
    fun dropsTheConnectionAndRefusesIt() {
        GraphQLStubServer.start("/graphql").use { server ->
            GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build().use { client ->
                // tag::stub-failure[]
                server.replyWith(Reply.disconnect())
                val dropped = assertThrows(GraphQLTransportException::class.java) { client.executeBlocking(getOrder("1")) }
                assertEquals(GraphQLTransportException.NO_STATUS, dropped.status)

                server.stop()
                assertThrows(GraphQLTransportException::class.java) { client.executeBlocking(getOrder("1")) }
                // end::stub-failure[]
            }
        }
    }

    @Test
    fun recordsWhatTheClientSent() {
        GraphQLStubServer.start("/graphql").use { server ->
            GraphQLHttpClient.builder()
                .endpoint(server.endpoint)
                .objectMapper(mapper)
                .sessionHeaders(mapOf("X-Tenant" to "acme"))
                .build().use { client ->
                    // tag::stub-recorded[]
                    server.replyWith(Reply.data(ORDER).withCookie("sid=one; Path=/"))
                    val session = client.newSession()
                    session.executeBlocking(getOrder("1"))
                    session.executeBlocking(getOrder("2"))

                    val requests = server.awaitRequests(2, Duration.ofSeconds(5))
                    assertEquals("GetOrder", requests[0].operationName())
                    assertEquals("acme", requests[0].header("x-tenant"))
                    assertEquals("2", requests[1].variables()!!.get("id")!!.stringValue)
                    assertNull(requests[0].cookie("sid"))
                    assertEquals("one", requests[1].cookie("sid"))
                    // end::stub-recorded[]
                }
        }
    }

    @Test
    fun leavesOutAnOmittedMapEntryAndSendsAnExplicitNull() {
        GraphQLStubServer.start("/graphql", Reply.data(ORDER)).use { server ->
            GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build().use { client ->
                client.executeBlocking(
                    GraphQLRequest.builder()
                        .document("query FindOrder(\$filter: OrderFilter) { order(filter: \$filter) { id } }")
                        .variable(
                            "filter",
                            mapOf(
                                "id" to InputValue.of("1"),
                                "note" to InputValue.nullValue<String>(),
                                "status" to InputValue.omitted<String>(),
                                "nested" to mapOf("status" to InputValue.omitted<String>()),
                            ),
                        )
                        .build(),
                )

                WireAssertions.assertVariables(server.onlyRequest, "{\"filter\":{\"id\":\"1\",\"note\":null,\"nested\":{}}}")
            }
        }
    }

    // tag::stub-junit[]
    @Test
    fun injectsTheServerOfTheClass(server: GraphQLStubServer) {
        server.replyWith(Reply.data(ORDER))
        GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build().use { client ->
            client.executeBlocking(getOrder("1"))

            assertEquals("/graphql", server.onlyRequest.path())
        }
    }
    // end::stub-junit[]
}
