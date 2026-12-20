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

import example.client.DescriptorClientTest.Profile;
import example.client.DescriptorClientTest.SearchProfile;
import example.client.DescriptorClientTest.SearchProfileVariables;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.testing.GraphQLFixtures;
import io.micronaut.graphql.tools.client.testing.GraphQLStubServer;
import io.micronaut.graphql.tools.client.testing.RecordedRequest;
import io.micronaut.graphql.tools.client.testing.RequestMatcher;
import io.micronaut.graphql.tools.client.testing.WireAssertions;
import io.micronaut.serde.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientFixturesTest {

    private static final ObjectMapper.CloseableObjectMapper MAPPER =
            ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client", "example.client");

    @AfterAll
    static void closeTheMapper() {
        MAPPER.close();
    }

    @Test
    void decodesAFixtureThroughTheDescriptor() {
        // tag::fixture-decode[]
        SearchProfile operation = new SearchProfile(new SearchProfileVariables("bob"));

        List<Profile> profiles = GraphQLFixtures.decodeData(operation, MAPPER, ClientFixturesTest.class, "search-profile.json");

        assertEquals(List.of(new Profile("bob", "Bob Di")), profiles);
        // end::fixture-decode[]
    }

    @Test
    void answersWithAFixture() {
        SearchProfile operation = new SearchProfile(new SearchProfileVariables("bob"));
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql");
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            // tag::fixture-reply[]
            server.on(RequestMatcher.operation("SearchProfile"))
                    .thenReply(GraphQLFixtures.dataReply(operation, MAPPER, ClientFixturesTest.class, "search-profile.json"));

            assertEquals(List.of(new Profile("bob", "Bob Di")), client.executeBlocking(operation).dataOrThrow());
            // end::fixture-reply[]
        }
    }

    @Test
    void assertsWhatTheClientSent() throws IOException {
        SearchProfile operation = new SearchProfile(new SearchProfileVariables("bob"));
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql",
                GraphQLFixtures.dataReply(operation, MAPPER, ClientFixturesTest.class, "search-profile.json"));
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            client.executeBlocking(operation);

            // tag::wire-assertion[]
            RecordedRequest request = server.getOnlyRequest();
            WireAssertions.assertOperationName(request, "SearchProfile");
            WireAssertions.assertVariables(request, "{\"contains\":\"bob\"}");

            // the same checks on the request that the descriptor encodes, with no server
            WireAssertions.assertVariables(operation, MAPPER, "{\"contains\":\"bob\"}");

            // the whole body, written by the mapper, so that a document with quotes or line breaks is escaped
            WireAssertions.assertBody(request, MAPPER.writeValueAsString(Map.of(
                    "query", SearchProfile.DOCUMENT,
                    "operationName", "SearchProfile",
                    "variables", Map.of("contains", "bob"))));
            // end::wire-assertion[]
        }
    }
}
