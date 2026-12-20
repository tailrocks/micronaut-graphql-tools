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
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

class ClientFixturesTest extends Specification {

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client', 'example.client')
    @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')
    @AutoCleanup GraphQLHttpClient.Managed client = GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build()

    def 'decodes a fixture through the descriptor'() {
        when:
        // tag::fixture-decode[]
        def operation = new SearchProfile(new SearchProfileVariables('bob'))

        def profiles = GraphQLFixtures.decodeData(operation, mapper, ClientFixturesTest, 'search-profile.json')
        // end::fixture-decode[]

        then:
        profiles == [new Profile('bob', 'Bob Di')]
    }

    def 'answers with a fixture'() {
        given:
        def operation = new SearchProfile(new SearchProfileVariables('bob'))

        when:
        // tag::fixture-reply[]
        server.on(RequestMatcher.operation('SearchProfile'))
                .thenReply(GraphQLFixtures.dataReply(operation, mapper, ClientFixturesTest, 'search-profile.json'))

        def result = client.executeBlocking(operation).dataOrThrow()
        // end::fixture-reply[]

        then:
        result == [new Profile('bob', 'Bob Di')]
    }

    def 'asserts what the client sent'() {
        given:
        def operation = new SearchProfile(new SearchProfileVariables('bob'))
        server.replyWith(GraphQLFixtures.dataReply(operation, mapper, ClientFixturesTest, 'search-profile.json'))
        client.executeBlocking(operation)

        when:
        // tag::wire-assertion[]
        def request = server.onlyRequest
        WireAssertions.assertOperationName(request, 'SearchProfile')
        WireAssertions.assertVariables(request, '{"contains":"bob"}')

        // the same checks on the request that the descriptor encodes, with no server
        WireAssertions.assertVariables(operation, mapper, '{"contains":"bob"}')

        // the whole body, written by the mapper, so that a document with quotes or line breaks is escaped
        WireAssertions.assertBody(request, mapper.writeValueAsString(
                [query: SearchProfile.DOCUMENT, operationName: 'SearchProfile', variables: [contains: 'bob']]))
        // end::wire-assertion[]

        then:
        noExceptionThrown()
    }
}
