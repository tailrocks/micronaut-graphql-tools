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

import example.codegen.current.model.EchoLong
import example.codegen.current.model.EchoLongVariables
import example.codegen.current.model.RecentBooks
import example.codegen.current.model.RecentBooksVariables
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.internal.GeneratorVersionGuard
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.Enumeration
import java.util.Properties

@MicronautTest
class StampedClientTest(private val server: EmbeddedServer) {

    @Test
    fun aClientWithoutAMapperDecodesTheGeneratedModelsOfTheStampedPackages() {
        val endpoint = URI.create(server.url.toString() + "/graphql")

        // tag::stamped-client[]
        GraphQLHttpClient.builder()
            .endpoint(endpoint)
            .build().use { client ->
                val response = client.executeBlocking(RecentBooks(RecentBooksVariables(InputValue.of(2))))
                assertEquals(2, response.dataOrThrow().size)
            }
        // end::stamped-client[]
    }

    @Test
    fun modelPackagesListThePackagesInsteadOfTheStamps() {
        val endpoint = URI.create(server.url.toString() + "/graphql")

        // tag::model-packages[]
        GraphQLHttpClient.builder()
            .endpoint(endpoint)
            .modelPackages("example.codegen.current.model")
            .build().use { client ->
                val response = client.executeBlocking(RecentBooks(RecentBooksVariables(InputValue.of(1))))
                assertEquals(1, response.dataOrThrow().size)
            }
        // end::model-packages[]

        // a model package that lacks the codec of a scalar leaves the request unencoded
        GraphQLHttpClient.builder()
            .endpoint(endpoint)
            .modelPackages("example.codegen.older.model")
            .build().use { client ->
                assertThrows(GraphQLClientException::class.java) {
                    client.executeBlocking(EchoLong(EchoLongVariables(7L)))
                }
            }
        GraphQLHttpClient.builder()
            .endpoint(endpoint)
            .modelPackages("example.codegen.current.model")
            .build().use { client ->
                assertEquals(7L, client.executeBlocking(EchoLong(EchoLongVariables(7L))).dataOrThrow())
            }
    }

    @Test
    fun aClientWithoutAMapperDecodesWithTheStampThatTheGeneratorWrote() {
        // the stamp of the classpath is written by hand; this one is the file that the generator wrote for the `current` client
        assumeTrue(System.getProperty("org.graalvm.nativeimage.imagecode") == null, "a native image has no generated directory")
        val root = System.getProperty("graphql.test.generated-stamp")
        assertNotNull(root, "the build gives the directory that holds the stamp of the generator")
        val file = Path.of(root).resolve(GeneratorVersionGuard.STAMP)
        val stamp = Properties().apply { Files.newBufferedReader(file, StandardCharsets.UTF_8).use { load(it) } }
        assertEquals("example.codegen.current.model", stamp.getProperty("packages"))
        val generated = file.toUri().toURL()
        val onlyTheGeneratedStamp = object : ClassLoader(javaClass.classLoader) {
            override fun getResources(name: String): Enumeration<URL> =
                if (GeneratorVersionGuard.STAMP == name) Collections.enumeration(listOf(generated)) else super.getResources(name)
        }
        val previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = onlyTheGeneratedStamp
        try {
            GraphQLHttpClient.builder()
                .endpoint(URI.create(server.url.toString() + "/graphql"))
                .build().use { client ->
                    assertEquals(2, client.executeBlocking(RecentBooks(RecentBooksVariables(InputValue.of(2)))).dataOrThrow().size)
                    assertEquals(7L, client.executeBlocking(EchoLong(EchoLongVariables(7L))).dataOrThrow())
                }
        } finally {
            Thread.currentThread().contextClassLoader = previous
        }
    }
}
