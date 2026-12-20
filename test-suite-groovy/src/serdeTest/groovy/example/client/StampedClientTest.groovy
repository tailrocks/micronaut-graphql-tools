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
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

@MicronautTest
class StampedClientTest extends Specification {

    @Inject
    EmbeddedServer server

    def 'a client without a mapper decodes the generated models of the stamped packages'() {
        given:
        URI endpoint = URI.create(server.URL.toString() + '/graphql')

        when:
        // tag::stamped-client[]
        GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .build()
        try {
            def response = client.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(2))))
            assert response.dataOrThrow().size() == 2
        } finally {
            client.close()
        }
        // end::stamped-client[]

        then:
        noExceptionThrown()
    }

    def 'modelPackages list the packages instead of the stamps'() {
        given:
        URI endpoint = URI.create(server.URL.toString() + '/graphql')

        when:
        // tag::model-packages[]
        GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .modelPackages('example.codegen.current.model')
                .build()
        try {
            def response = client.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(1))))
            assert response.dataOrThrow().size() == 1
        } finally {
            client.close()
        }
        // end::model-packages[]

        then:
        noExceptionThrown()

        when: 'a model package that lacks the codec of a scalar leaves the request unencoded'
        GraphQLHttpClient.Managed older = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .modelPackages('example.codegen.older.model')
                .build()
        try {
            older.executeBlocking(new EchoLong(new EchoLongVariables(7L)))
        } finally {
            older.close()
        }

        then:
        thrown(GraphQLClientException)

        when: 'the package of the codec is listed'
        GraphQLHttpClient.Managed current = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .modelPackages('example.codegen.current.model')
                .build()
        def echoed
        try {
            echoed = current.executeBlocking(new EchoLong(new EchoLongVariables(7L))).dataOrThrow()
        } finally {
            current.close()
        }

        then:
        echoed == 7L
    }

    def 'a client without a mapper decodes with the stamp that the generator wrote'() {
        given: 'the stamp of the classpath is written by hand; this one is the file that the generator wrote for the current client'
        String root = System.getProperty('graphql.test.generated-stamp')
        assert root != null: 'the build gives the directory that holds the stamp of the generator'
        Path file = Path.of(root).resolve(GeneratorVersionGuard.STAMP)
        Properties stamp = new Properties()
        Files.newBufferedReader(file, StandardCharsets.UTF_8).withCloseable { stamp.load(it) }
        URL generated = file.toUri().toURL()
        ClassLoader onlyTheGeneratedStamp = new ClassLoader(getClass().classLoader) {
            @Override
            Enumeration<URL> getResources(String name) throws IOException {
                GeneratorVersionGuard.STAMP == name ? Collections.enumeration([generated]) : super.getResources(name)
            }
        }
        ClassLoader previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = onlyTheGeneratedStamp
        def sizes
        def echoed

        when:
        try {
            GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                    .endpoint(URI.create(server.URL.toString() + '/graphql'))
                    .build()
            try {
                sizes = client.executeBlocking(new RecentBooks(new RecentBooksVariables(InputValue.of(2)))).dataOrThrow().size()
                echoed = client.executeBlocking(new EchoLong(new EchoLongVariables(7L))).dataOrThrow()
            } finally {
                client.close()
            }
        } finally {
            Thread.currentThread().contextClassLoader = previous
        }

        then:
        stamp.getProperty('packages') == 'example.codegen.current.model'
        sizes == 2
        echoed == 7L
    }
}
