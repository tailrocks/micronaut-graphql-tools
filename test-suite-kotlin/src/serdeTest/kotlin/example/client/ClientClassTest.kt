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

import example.codegen.current.GeneratedOperations
import example.codegen.current.model.SearchProfileSearchProfile
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * The generated client class, bound to a client that is built at run time with `GraphQLHttpClient.builder()`.
 */
@MicronautTest
class ClientClassTest(private val server: EmbeddedServer, private val mapper: ObjectMapper, private val gate: ResponseGate) {

    @Test
    fun aGeneratedClassIsBoundToAClientThatIsBuiltAtRunTime() {
        // tag::client-class[]
        GraphQLHttpClient.builder()
            .endpoint(URI.create(server.url.toString() + "/graphql"))
            .objectMapper(mapper)
            .build().use { http ->
                val operations = GeneratedOperations(http)

                val profiles = operations.searchProfile("bob", InputValue.omitted())

                assertEquals(listOf(SearchProfileSearchProfile("bob", "Bob Di")), profiles)
                assertEquals(5, operations.allBooks().size)
                assertEquals(42L, operations.echoLong(42L))
            }
        // end::client-class[]
    }

    @Test
    fun theFutureMethodDoesNotBlockTheCaller() {
        GraphQLHttpClient.builder()
            .endpoint(URI.create(server.url.toString() + "/graphql"))
            .objectMapper(mapper)
            .build().use { http ->
                val operations = GeneratedOperations(http)

                gate.hold()
                try {
                    // tag::client-class-future[]
                    val profiles = operations.searchProfileAsync("bob", InputValue.omitted())

                    assertFalse(profiles.isDone)
                    // end::client-class-future[]

                    gate.release()
                    assertEquals(listOf(SearchProfileSearchProfile("bob", "Bob Di")), profiles.get(10, TimeUnit.SECONDS))
                } finally {
                    gate.release()
                }
            }
    }

    @Test
    fun aClosedClientFailsTheCallsOfTheClassBoundToIt() {
        val http = GraphQLHttpClient.builder()
            .endpoint(URI.create(server.url.toString() + "/graphql"))
            .objectMapper(mapper)
            .build()
        val operations = GeneratedOperations(http)
        http.close()

        assertThrows(IllegalStateException::class.java) { operations.allBooks() }
    }
}
