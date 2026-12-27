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
import io.micronaut.graphql.tools.client.Upload
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.serde.ObjectMapper
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files

@MicronautTest
class LowLevelClientTest(
    @GraphQLClient("/") private val client: GraphQLHttpClient,
    @Client("/") private val transport: HttpClient
) {

    @Serdeable
    data class Profile(val username: String, val fullName: String)

    @Serdeable
    data class Search(val searchProfile: List<Profile>)

    @Test
    fun aTypedQueryDecodesTheData() {
        // tag::typed-query[]
        val request = GraphQLRequest.builder(Search::class.java)
            .document("query Find(\$contains: String!) { searchProfile(contains: \$contains) { username fullName } }")
            .operationName("Find")
            .variable("contains", "bob")
            .build()

        val response = client.executeBlocking(request)

        assertEquals(listOf(Profile("bob", "Bob Di")), response.requireData().searchProfile)
        // end::typed-query[]
        assertEquals(200, response.httpResponse()!!.code())
    }

    @Test
    fun aDynamicQueryDecodesAMap() {
        // tag::dynamic-query[]
        val response = client.executeBlocking(
            GraphQLRequest.builder().document("{ searchProfile(contains: \"bob\") { username } }").build()
        )

        assertEquals(mapOf("searchProfile" to listOf(mapOf("username" to "bob"))), response.dataOrThrow())
        // end::dynamic-query[]
    }

    @Test
    fun anUploadIsSentWithTheRequest() {
        LoopbackServer().use { server ->
            ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                GraphQLHttpClient.builder().endpoint(server.endpoint()).objectMapper(mapper)
                    .httpClient(transport).build().use { uploadClient ->
                    // tag::upload-file[]
                    val cover = Upload.ofBytes("dune.png", "image/png", byteArrayOf(1, 2, 3))
                    val request = GraphQLRequest.builder()
                        .document("mutation(\$input: BookInput!) { addBook(input: \$input) { id } }")
                        .operationType(OperationType.MUTATION)
                        .variable("input", mapOf("title" to "Dune", "cover" to cover))
                        .build()

                    val response = uploadClient.executeBlocking(request)
                    // end::upload-file[]
                    assertEquals(mapOf("addBook" to mapOf("id" to "1")), response.dataOrThrow())
                }
            }
        }
    }

    @Test
    fun anUploadIsSentAsAMultipartPartAtItsPath() {
        val file = Files.createTempFile("upload-example", ".csv")
        try {
            Files.writeString(file, "a,b\n1,2\n")
            LoopbackServer().use { server ->
                ObjectMapper.create(emptyMap<String, Any>(), "io.micronaut.graphql.tools.client").use { mapper ->
                    GraphQLHttpClient.builder().endpoint(server.endpoint()).objectMapper(mapper)
                        .httpClient(transport).build().use { uploadClient ->
                        val request = GraphQLRequest.builder()
                            .document("mutation(\$input: BookInput!) { addBook(input: \$input) { id } }")
                            .operationType(OperationType.MUTATION)
                            .variable(
                                "input", mapOf(
                                    "title" to "Dune",
                                    "cover" to Upload.ofBytes("dune.png", "image/png", byteArrayOf(1, 2, 3)),
                                    "sample" to Upload.ofPath(file)
                                )
                            )
                            .build()

                        uploadClient.executeBlocking(request)

                        assertTrue(server.contentType.startsWith("multipart/form-data"))
                        assertTrue(server.body.contains("variables.input.cover"))
                        assertTrue(server.body.contains("variables.input.sample"))
                        assertTrue(server.body.contains("filename=\"dune.png\""))
                        assertTrue(server.body.contains("a,b\n1,2\n"))
                    }
                }
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    /** Answers every request with one book, so the example needs no server of its own. */
    private class LoopbackServer : AutoCloseable {
        private val server: HttpServer = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        @Volatile var contentType: String = ""
        @Volatile var body: String = ""

        init {
            server.createContext("/graphql", ::answer)
            server.start()
        }

        fun endpoint(): URI = URI.create("http://localhost:${server.address.port}/graphql")

        private fun answer(exchange: HttpExchange) {
            try {
                contentType = exchange.requestHeaders.getFirst("Content-Type") ?: ""
                body = String(exchange.requestBody.readAllBytes(), StandardCharsets.ISO_8859_1)
                val bytes = "{\"data\":{\"addBook\":{\"id\":\"1\"}}}".toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.set("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            } finally {
                exchange.close()
            }
        }

        override fun close() {
            server.stop(0)
        }
    }
}
