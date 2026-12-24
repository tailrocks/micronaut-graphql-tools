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
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import java.time.Duration
import java.util.concurrent.CompletableFuture

/**
 * A client that extends another client does not get its operations, whichever of the two is called first. Each test starts its
 * own application, so that no client was called before.
 */
@MicronautTest(rebuildContext = true)
class InheritedOperationTest {

    private val wait = Duration.ofSeconds(10)

    @GraphQLClient("/", schema = "server")
    interface Base {
        @GraphQLOperation("query EchoLong(\$value: Long!) { echoLong(value: \$value) }")
        fun blocking(value: Long): Long

        @GraphQLOperation("query EchoLong(\$value: Long!) { echoLong(value: \$value) }")
        fun future(value: Long): CompletableFuture<Long>

        @GraphQLOperation("query EchoLong(\$value: Long!) { echoLong(value: \$value) }")
        fun reactive(value: Long): Publisher<Long>
    }

    @GraphQLClient("/", endpoint = "/not-the-base", schema = "server")
    interface Child : Base

    @GraphQLClient(id = "/", webSocketEndpoint = "/open-subscriptions", schema = "ticks")
    interface BaseTicks {
        @GraphQLOperation("subscription Ticks(\$count: Int) { ticks(count: \$count) }")
        fun ticks(count: Int): Publisher<Int>
    }

    @GraphQLClient(id = "/", webSocketEndpoint = "/not-the-base", schema = "ticks")
    interface ChildTicks : BaseTicks

    @Inject
    lateinit var context: BeanContext

    lateinit var base: Base

    @Inject
    lateinit var child: Child

    lateinit var baseTicks: BaseTicks

    @Inject
    lateinit var childTicks: ChildTicks

    // a child is a bean of the parent type too, so the parent is picked from the beans of that type
    @BeforeEach
    fun pickTheParents() {
        base = context.getBeansOfType(Base::class.java).first { it !is Child }
        baseTicks = context.getBeansOfType(BaseTicks::class.java).first { it !is ChildTicks }
    }

    @Test
    fun theChildHasNoOperationAfterTheParentWasCalled() {
        theParentAnswers()

        theChildFails()
    }

    @Test
    fun theChildHasNoOperationBeforeTheParentWasCalled() {
        theChildFails()

        theParentAnswers()
    }

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    fun theChildHasNoSubscriptionAfterTheParentWasCalled() {
        assertEquals(listOf(1), Flux.from(baseTicks.ticks(1)).collectList().block(wait))

        assertMissing { childTicks.ticks(1) }
    }

    @Test
    @DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk") // the JDK HTTP client has no WebSocket support
    fun theChildHasNoSubscriptionBeforeTheParentWasCalled() {
        assertMissing { childTicks.ticks(1) }

        assertEquals(listOf(1), Flux.from(baseTicks.ticks(1)).collectList().block(wait))
    }

    private fun theParentAnswers() {
        assertEquals(1L, base.blocking(1L))
        assertEquals(2L, base.future(2L).join())
        assertEquals(3L, Flux.from(base.reactive(3L)).blockFirst(wait))
    }

    private fun theChildFails() {
        assertMissing { child.blocking(1L) }
        assertMissing { child.future(2L) }
        assertMissing { child.reactive(3L) }
    }

    private fun assertMissing(call: () -> Unit) {
        val failure = assertThrows(GraphQLClientException::class.java) { call() }
        assertEquals(GraphQLClientException.MISSING_OPERATION, failure.code)
        assertTrue(failure.message!!.contains("declare it on the client interface itself"), failure.message)
    }
}
