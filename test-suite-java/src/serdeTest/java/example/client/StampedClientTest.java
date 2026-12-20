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
package example.client;

import example.codegen.current.model.EchoLong;
import example.codegen.current.model.EchoLongVariables;
import example.codegen.current.model.RecentBooks;
import example.codegen.current.model.RecentBooksRecentBooks;
import example.codegen.current.model.RecentBooksVariables;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.internal.GeneratorVersionGuard;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@MicronautTest
class StampedClientTest {

    @Inject
    EmbeddedServer server;

    @Test
    void aClientWithoutAMapperDecodesTheGeneratedModelsOfTheStampedPackages() {
        URI endpoint = URI.create(server.getURL() + "/graphql");

        // tag::stamped-client[]
        try (GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .build()) {
            GraphQLResponse<List<RecentBooksRecentBooks>> response =
                    client.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(2))));
            assertEquals(2, response.dataOrThrow().size());
        }
        // end::stamped-client[]
    }

    @Test
    void modelPackagesListThePackagesInsteadOfTheStamps() {
        URI endpoint = URI.create(server.getURL() + "/graphql");

        // tag::model-packages[]
        try (GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .modelPackages("example.codegen.current.model")
                .build()) {
            GraphQLResponse<List<RecentBooksRecentBooks>> response =
                    client.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(1))));
            assertEquals(1, response.dataOrThrow().size());
        }
        // end::model-packages[]

        // a model package that lacks the codec of a scalar leaves the request unencoded
        try (GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .modelPackages("example.codegen.older.model")
                .build()) {
            assertThrows(GraphQLClientException.class, () -> client.executeBlocking(new EchoLong(new EchoLongVariables(7L))));
        }
        try (GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .modelPackages("example.codegen.current.model")
                .build()) {
            assertEquals(7L, client.executeBlocking(new EchoLong(new EchoLongVariables(7L))).dataOrThrow());
        }
    }

    @Test
    void aClientWithoutAMapperDecodesWithTheStampThatTheGeneratorWrote() throws IOException {
        // the stamp of the classpath is written by hand; this one is the file that the generator wrote for the `current` client
        assumeTrue(System.getProperty("org.graalvm.nativeimage.imagecode") == null, "a native image has no generated directory");
        String root = System.getProperty("graphql.test.generated-stamp");
        assertNotNull(root, "the build gives the directory that holds the stamp of the generator");
        Path file = Path.of(root).resolve(GeneratorVersionGuard.STAMP);
        Properties stamp = new Properties();
        try (var in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            stamp.load(in);
        }
        assertEquals("example.codegen.current.model", stamp.getProperty("packages"));
        URL generated = file.toUri().toURL();
        ClassLoader onlyTheGeneratedStamp = new ClassLoader(getClass().getClassLoader()) {
            @Override
            public Enumeration<URL> getResources(String name) throws IOException {
                return GeneratorVersionGuard.STAMP.equals(name) ? Collections.enumeration(List.of(generated)) : super.getResources(name);
            }
        };
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(onlyTheGeneratedStamp);
        try (GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(URI.create(server.getURL() + "/graphql"))
                .build()) {
            assertEquals(2, client.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(2)))).dataOrThrow().size());
            assertEquals(7L, client.executeBlocking(new EchoLong(new EchoLongVariables(7L))).dataOrThrow());
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }
}
