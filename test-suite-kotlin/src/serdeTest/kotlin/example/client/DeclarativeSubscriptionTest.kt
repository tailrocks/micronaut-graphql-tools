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

import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty
import reactor.core.publisher.Flux
import java.time.Duration

// the JDK HTTP client has no WebSocket support
@DisabledIfSystemProperty(named = "graphql.test.http-client", matches = "jdk")
@MicronautTest
class DeclarativeSubscriptionTest(private val client: TicksClient) {

    private val wait = Duration.ofSeconds(10)

    @Test
    fun aPublisherMethodStreamsTheRootFieldAndCompletesWithTheServer() {
        // tag::stream[]
        val ticks = Flux.from(client.ticks(3)).collectList().block(wait)

        assertEquals(listOf(1, 2, 3), ticks)
        // end::stream[]
    }

    @Test
    fun aStreamOfResponsesKeepsTheResponseOfEachResult() {
        val responses: List<GraphQLResponse<Int>> = Flux.from(client.responses(2)).collectList().block(wait)!!

        assertEquals(listOf(1, 2), responses.map { it.data() })
    }

    @Test
    fun aFlowMethodStreamsTheRootField() = runBlocking {
        assertEquals(listOf(1, 2, 3), client.flow(3).toList())
    }

    @Test
    fun eachSubscriptionOfTheStreamOpensAConnection() {
        val stream = Flux.from(client.ticks(1))

        assertEquals(listOf(1), stream.collectList().block(wait))
        assertEquals(listOf(1), stream.collectList().block(wait))
    }
}
