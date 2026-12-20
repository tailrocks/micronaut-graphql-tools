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
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

import java.util.concurrent.TimeUnit

/**
 * The generated client class, bound to a client that is built at run time with {@code GraphQLHttpClient.builder()}.
 */
@MicronautTest
class ClientClassTest extends Specification {

    @Inject
    EmbeddedServer server

    @Inject
    ObjectMapper mapper

    @Inject
    ResponseGate gate

    def 'a generated class is bound to a client that is built at run time'() {
        expect:
        // tag::client-class[]
        def http = GraphQLHttpClient.builder().endpoint(URI.create(server.URL.toString() + '/graphql')).objectMapper(mapper).build()
        def operations = new GeneratedOperations(http)

        operations.searchProfile('bob', InputValue.omitted()) == [new SearchProfileSearchProfile('bob', 'Bob Di')]
        operations.allBooks().size() == 5
        operations.echoLong(42L) == 42L
        // end::client-class[]

        cleanup:
        http?.close()
    }

    def 'the future method does not block the caller'() {
        given:
        def http = GraphQLHttpClient.builder().endpoint(URI.create(server.URL.toString() + '/graphql')).objectMapper(mapper).build()
        def operations = new GeneratedOperations(http)
        gate.hold()

        when:
        // tag::client-class-future[]
        def profiles = operations.searchProfileAsync('bob', InputValue.omitted())

        assert !profiles.done
        // end::client-class-future[]
        gate.release()

        then:
        profiles.get(10, TimeUnit.SECONDS) == [new SearchProfileSearchProfile('bob', 'Bob Di')]

        cleanup:
        gate.release()
        http?.close()
    }

    def 'a closed client fails the calls of the class bound to it'() {
        given:
        def http = GraphQLHttpClient.builder().endpoint(URI.create(server.URL.toString() + '/graphql')).objectMapper(mapper).build()
        def operations = new GeneratedOperations(http)
        http.close()

        when:
        operations.allBooks()

        then:
        thrown(IllegalStateException)
    }
}
