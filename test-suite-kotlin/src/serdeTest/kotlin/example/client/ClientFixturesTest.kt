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

import example.client.DescriptorClientTest.Profile
import example.client.DescriptorClientTest.SearchProfile
import example.client.DescriptorClientTest.SearchProfileVariables
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.testing.GraphQLFixtures
import io.micronaut.graphql.tools.client.testing.GraphQLStubServer
import io.micronaut.graphql.tools.client.testing.RequestMatcher
import io.micronaut.graphql.tools.client.testing.WireAssertions
import io.micronaut.serde.ObjectMapper
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ClientFixturesTest {

    companion object {
        private val mapper: ObjectMapper.CloseableObjectMapper =
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client", "example.client")

        @AfterAll
        @JvmStatic
        fun closeTheMapper() {
            mapper.close()
        }
    }

    @Test
    fun decodesAFixtureThroughTheDescriptor() {
        // tag::fixture-decode[]
        val operation = SearchProfile(SearchProfileVariables("bob"))

        val profiles = GraphQLFixtures.decodeData(operation, mapper, ClientFixturesTest::class.java, "search-profile.json")

        assertEquals(listOf(Profile("bob", "Bob Di")), profiles)
        // end::fixture-decode[]
    }

    @Test
    fun answersWithAFixture() {
        val operation = SearchProfile(SearchProfileVariables("bob"))
        GraphQLStubServer.start("/graphql").use { server ->
            GraphQLHttpClient.builder()
                .endpoint(server.endpoint)
                .objectMapper(mapper)
                .build().use { client ->
                    // tag::fixture-reply[]
                    server.on(RequestMatcher.operation("SearchProfile"))
                        .thenReply(GraphQLFixtures.dataReply(operation, mapper, ClientFixturesTest::class.java, "search-profile.json"))

                    assertEquals(listOf(Profile("bob", "Bob Di")), client.executeBlocking(operation).dataOrThrow())
                    // end::fixture-reply[]
                }
        }
    }

    @Test
    fun assertsWhatTheClientSent() {
        val operation = SearchProfile(SearchProfileVariables("bob"))
        GraphQLStubServer.start(
            "/graphql",
            GraphQLFixtures.dataReply(operation, mapper, ClientFixturesTest::class.java, "search-profile.json")
        ).use { server ->
            GraphQLHttpClient.builder()
                .endpoint(server.endpoint)
                .objectMapper(mapper)
                .build().use { client ->
                    client.executeBlocking(operation)

                    // tag::wire-assertion[]
                    val request = server.onlyRequest
                    WireAssertions.assertOperationName(request, "SearchProfile")
                    WireAssertions.assertVariables(request, "{\"contains\":\"bob\"}")

                    // the same checks on the request that the descriptor encodes, with no server
                    WireAssertions.assertVariables(operation, mapper, "{\"contains\":\"bob\"}")

                    // the whole body, written by the mapper, so that a document with quotes or line breaks is escaped
                    WireAssertions.assertBody(
                        request,
                        mapper.writeValueAsString(
                            mapOf(
                                "query" to SearchProfile.DOCUMENT,
                                "operationName" to "SearchProfile",
                                "variables" to mapOf("contains" to "bob")
                            )
                        )
                    )
                    // end::wire-assertion[]
                }
        }
    }
}
