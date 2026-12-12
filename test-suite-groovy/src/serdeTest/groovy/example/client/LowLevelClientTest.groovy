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
import groovy.transform.Canonical
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.Upload
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.serde.ObjectMapper
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets

@MicronautTest
class LowLevelClientTest extends Specification {

    @Serdeable
    @Canonical
    static class Profile {
        String username
        String fullName
    }

    @Serdeable
    @Canonical
    static class Search {
        List<Profile> searchProfile
    }

    @Inject
    @GraphQLClient('/')
    GraphQLHttpClient client

    @Inject
    @Client('/')
    HttpClient transport

    def 'a typed query decodes the data'() {
        expect:
        // tag::typed-query[]
        GraphQLRequest<Search> request = GraphQLRequest.builder(Search)
                .document('query Find($contains: String!) { searchProfile(contains: $contains) { username fullName } }')
                .operationName('Find')
                .variable('contains', 'bob')
                .build()

        GraphQLResponse<Search> response = client.executeBlocking(request)

        response.dataOrThrow().searchProfile == [new Profile('bob', 'Bob Di')]
        // end::typed-query[]
        response.httpResponse().code() == 200
    }

    def 'a dynamic query decodes a map'() {
        expect:
        // tag::dynamic-query[]
        GraphQLResponse<Map<String, Object>> response = client.executeBlocking(
                GraphQLRequest.builder().document('{ searchProfile(contains: "bob") { username } }').build())

        response.dataOrThrow() == [searchProfile: [[username: 'bob']]]
        // end::dynamic-query[]
    }

    def 'an upload is sent with its request'() {
        given:
        LoopbackServer server = new LoopbackServer()
        ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), 'io.micronaut.graphql.tools.client')
        GraphQLHttpClient.Managed uploadClient = GraphQLHttpClient.builder().endpoint(server.endpoint()).objectMapper(mapper)
                .httpClient(transport).build()

        when:
        // tag::upload-file[]
        Upload cover = Upload.ofBytes('dune.png', 'image/png', [1, 2, 3] as byte[])
        GraphQLRequest<Map<String, Object>> request = GraphQLRequest.builder()
                .document('mutation($input: BookInput!) { addBook(input: $input) { id } }')
                .operationType(OperationType.MUTATION)
                .variable('input', [title: 'Dune', cover: cover])
                .build()

        GraphQLResponse<Map<String, Object>> response = uploadClient.executeBlocking(request)
        // end::upload-file[]

        then:
        response.dataOrThrow() == [addBook: [id: '1']]

        cleanup:
        uploadClient?.close()
        mapper?.close()
        server?.close()
    }

    /** Answers every request with one book, so the example needs no server of its own. */
    private static final class LoopbackServer implements AutoCloseable {

        private final HttpServer server

        private LoopbackServer() {
            this.server = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
            this.server.createContext('/graphql') { HttpExchange exchange -> answer(exchange) }
            this.server.start()
        }

        private URI endpoint() {
            URI.create("http://localhost:${server.address.port}/graphql")
        }

        private void answer(HttpExchange exchange) {
            try {
                exchange.requestBody.readAllBytes()
                byte[] bytes = '{"data":{"addBook":{"id":"1"}}}'.getBytes(StandardCharsets.UTF_8)
                exchange.responseHeaders.set('Content-Type', 'application/json')
                exchange.sendResponseHeaders(200, bytes.length)
                exchange.responseBody.write(bytes)
            } finally {
                exchange.close()
            }
        }

        @Override
        void close() {
            server.stop(0)
        }
    }
}
