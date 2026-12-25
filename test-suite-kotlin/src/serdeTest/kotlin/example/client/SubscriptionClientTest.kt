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

import io.micronaut.context.BeanContext
import io.micronaut.context.annotation.Property
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient
import io.micronaut.http.client.LoadBalancer
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.websocket.WebSocketClient
import io.micronaut.websocket.WebSocketClientRegistry
import jakarta.inject.Inject
import jakarta.inject.Named
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import reactor.core.publisher.Flux
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

// the JDK HTTP client has no WebSocket support
@DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk")
@MicronautTest
@Property(name = "micronaut.graphql.tools.client.subscriptions.max-pending-results", value = "2")
class SubscriptionClientTest(
    // tag::client[]
    @GraphQLClient(id = "/", webSocketEndpoint = "/subscriptions") private val client: GraphQLWebSocketClient,
    // end::client[]
    @GraphQLClient(id = "/", webSocketEndpoint = "/legacy-subscriptions") private val legacy: GraphQLWebSocketClient,
    @GraphQLClient(id = "/", webSocketEndpoint = "/subscriptions") private val http: GraphQLHttpClient
) {

    @Inject
    lateinit var subscriptions: GraphQLClientConfiguration.Subscriptions

    @Inject
    lateinit var codec: GraphQLCodec

    @Inject
    lateinit var webSocketClients: WebSocketClientRegistry<*>

    @Inject
    lateinit var beanContext: BeanContext

    @Inject
    @Named(TaskExecutors.SCHEDULED)
    lateinit var scheduler: TaskScheduler

    // tag::models[]
    @Serdeable
    data class Tick(val ticks: Int)

    @Serdeable
    data class Credentials(val token: String)
    // end::models[]

    private fun ticks(hang: Boolean, label: String = UUID.randomUUID().toString(), count: Int = 3): GraphQLRequest<Tick> =
        GraphQLRequest.builder(Tick::class.java)
            .document("subscription Ticks(\$hang: Boolean, \$label: String, \$count: Int) { ticks }")
            .operationName("Ticks")
            .variable("hang", hang)
            .variable("label", label)
            .variable("count", count)
            .build()

    @Test
    fun anAuthenticatedSubscriptionStreamsTheResults() {
        // tag::authenticated[]
        val label = UUID.randomUUID().toString()
        val results = Flux.from(client.subscribe(ticks(false, label), Credentials("secret")))
            .collectList().block(WAIT)!!

        assertEquals(listOf(Tick(1), Tick(2), Tick(3)), results.map { it.data() })
        // end::authenticated[]
        assertEquals("{\"type\":\"connection_init\",\"payload\":{\"token\":\"secret\"}}", SubscriptionServer.connection(label).received[0])
    }

    @Test
    fun aSubscriptionOfASessionCarriesTheHeadersAndTheCookiesOfTheSession() {
        // tag::session-subscription[]
        val session = http.newSession(mapOf("X-Tenant" to "books"))
        session.setHeader("Authorization", "Bearer login-token")
        session.addCookie(GraphQLSession.Cookie.of("sid", "abc"))

        // the handshake of each subscription carries the headers and the cookies that match its path
        val socket = session.webSocket()
        val label = UUID.randomUUID().toString()
        val results = Flux.from(socket.subscribe(ticks(false, label), Credentials("secret")))
            .collectList().block(WAIT)!!
        // end::session-subscription[]

        assertEquals(3, results.size)
        val handshake = SubscriptionServer.connection(label).headers
        assertEquals("books", handshake["x-tenant"])
        assertEquals("Bearer login-token", handshake["authorization"])
        assertEquals("sid=abc", handshake["cookie"])

        session.setHeader("X-Tenant", "films")
        val next = UUID.randomUUID().toString()
        Flux.from(socket.subscribe(ticks(false, next), Credentials("secret"))).collectList().block(WAIT)
        assertEquals("films", SubscriptionServer.connection(next).headers["x-tenant"])
        assertEquals("books", SubscriptionServer.connection(label).headers["x-tenant"])
    }

    @Test
    fun aMapIsAConnectionPayloadToo() {
        val results = Flux.from(client.subscribe(ticks(false), mapOf("token" to "secret"))).collectList().block(WAIT)!!

        assertEquals(3, results.size)
    }

    @Test
    fun aRejectionIsItsOwnException() {
        // tag::rejected[]
        val rejected = assertThrows(GraphQLConnectionRejectedException::class.java) {
            Flux.from(client.subscribe(ticks(false), Credentials("wrong"))).blockLast(WAIT)
        }

        assertEquals(4403, rejected.closeCode)
        // end::rejected[]
        assertEquals("connection-rejected", rejected.code)
    }

    @Test
    fun aMissingAcknowledgementIsItsOwnException() {
        // tag::ack-timeout[]
        val timeout = assertThrows(GraphQLConnectionTimeoutException::class.java) {
            Flux.from(client.subscribe(ticks(false), Credentials("silent"))).blockLast(WAIT)
        }

        assertEquals(Duration.ofSeconds(3), timeout.timeout)
        // end::ack-timeout[]
        assertEquals("connection-ack-timeout", timeout.code)
    }

    @Test
    fun aServerThatNeverAnswersTheUpgradeTimesOutTheHandshake() {
        ServerSocket(0).use { silent ->
            val accepted = AtomicReference<Socket>()
            val acceptor = thread(isDaemon = true, name = "silent-upgrade-server") {
                try {
                    accepted.set(silent.accept())
                } catch (closedByTheTest: IOException) {
                    // the socket is closed by the test
                }
            }
            val transport: WebSocketClient = webSocketClients.resolveWebSocketClient(
                null, LoadBalancer.fixed(URI.create("ws://localhost:${silent.localPort}")), null, beanContext)
            try {
                val handshaking = DefaultGraphQLWebSocketClient(transport, codec, scheduler, subscriptions.connectionAckTimeout, null, 2, "/graphql-ws")

                val timeout = assertThrows(GraphQLConnectionTimeoutException::class.java) {
                    Flux.from(handshaking.subscribe(ticks(false))).blockLast(WAIT)
                }

                assertEquals(subscriptions.connectionAckTimeout, timeout.timeout)
                assertEquals("connection-ack-timeout", timeout.code)
                acceptor.join(WAIT.toMillis())
                assertNotNull(accepted.get(), "the server socket accepted the TCP connection")
            } finally {
                transport.close()
                accepted.get()?.close()
            }
        }
    }

    @Test
    fun aTransportCloseCodeIsReportedWithTheCode() {
        // tag::close-code[]
        val closed = assertThrows(GraphQLSubscriptionException::class.java) {
            Flux.from(client.subscribe(ticks(false), Credentials("expired"))).blockLast(WAIT)
        }

        assertEquals(4401, closed.closeCode)
        // end::close-code[]
        assertEquals("subscription-closed", closed.code)
    }

    @Test
    fun cancellingSendsCompleteAndClosesWithNormalClosure() {
        // tag::cancel[]
        val label = UUID.randomUUID().toString()
        val first = Flux.from(client.subscribe(ticks(true, label, 1), Credentials("secret")))
            .take(1).collectList().block(WAIT)!!

        assertEquals(listOf(Tick(1)), first.map { it.data() })
        // end::cancel[]
        val connection = SubscriptionServer.connection(label)
        assertEquals(1000, connection.closed.get(WAIT.seconds, TimeUnit.SECONDS))
        assertEquals(COMPLETE, connection.received.last())
    }

    @Test
    fun anAuthenticatedSubscriptionFailsWhenItsConfiguredPendingResultLimitIsExceeded() {
        val label = UUID.randomUUID().toString()
        val terminal = CountDownLatch(1)
        val results = AtomicInteger()
        val completed = AtomicBoolean()
        val failure = AtomicReference<Throwable>()
        val demand = AtomicReference<Subscription>()

        client.subscribe(ticks(true, label), Credentials("secret")).subscribe(object : Subscriber<GraphQLResponse<Tick>> {
            override fun onSubscribe(subscription: Subscription) {
                // Keep demand at zero so the server's three results exceed the configured limit of two.
                demand.set(subscription)
            }

            override fun onNext(result: GraphQLResponse<Tick>) {
                results.incrementAndGet()
            }

            override fun onError(throwable: Throwable) {
                failure.set(throwable)
                terminal.countDown()
            }

            override fun onComplete() {
                completed.set(true)
                terminal.countDown()
            }
        })

        val terminated = terminal.await(WAIT.seconds, TimeUnit.SECONDS)
        if (!terminated) {
            demand.get().cancel()
        }
        assertTrue(terminated)
        assertTrue(failure.get() is GraphQLSubscriptionOverflowException)
        val overflow = failure.get() as GraphQLSubscriptionOverflowException
        assertEquals("subscription-overflow", overflow.code)
        assertEquals(1008, overflow.closeCode)
        assertEquals(0, results.get())
        assertFalse(completed.get())
        assertEquals(1008, SubscriptionServer.connection(label).closed.get(WAIT.seconds, TimeUnit.SECONDS))
    }

    @Test
    fun aServerThatSpeaksAnotherSubprotocolIsNamed() {
        // tag::subprotocol[]
        val mismatch = assertThrows(GraphQLSubprotocolException::class.java) {
            Flux.from(legacy.subscribe(ticks(false))).blockLast(WAIT)
        }

        assertEquals("graphql-transport-ws", mismatch.offered)
        assertEquals("", mismatch.negotiated)
        // end::subprotocol[]
        assertTrue(mismatch.message!!.contains("graphql-transport-ws"))
    }

    companion object {
        private val WAIT: Duration = Duration.ofSeconds(10)
        private const val COMPLETE = "{\"id\":\"1\",\"type\":\"complete\"}"
    }
}
