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

import example.codegen.current.GeneratedOperations;
import example.codegen.current.model.SearchProfileSearchProfile;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The generated client class, bound to a client that is built at run time with {@code GraphQLHttpClient.builder()}.
 */
@MicronautTest
class ClientClassTest {

    @Inject
    EmbeddedServer server;

    @Inject
    ObjectMapper mapper;

    @Inject
    ResponseGate gate;

    @Test
    void aGeneratedClassIsBoundToAClientThatIsBuiltAtRunTime() {
        // tag::client-class[]
        try (GraphQLHttpClient.Managed http = GraphQLHttpClient.builder()
                .endpoint(URI.create(server.getURL() + "/graphql"))
                .objectMapper(mapper)
                .build()) {
            GeneratedOperations operations = new GeneratedOperations(http);

            List<SearchProfileSearchProfile> profiles = operations.searchProfile("bob", InputValue.omitted());

            assertEquals(List.of(new SearchProfileSearchProfile("bob", "Bob Di")), profiles);
            assertEquals(5, operations.allBooks().size());
            assertEquals(Long.valueOf(42), operations.echoLong(42L));
        }
        // end::client-class[]
    }

    @Test
    void theFutureMethodDoesNotBlockTheCaller() throws Exception {
        try (GraphQLHttpClient.Managed http = GraphQLHttpClient.builder()
                .endpoint(URI.create(server.getURL() + "/graphql"))
                .objectMapper(mapper)
                .build()) {
            GeneratedOperations operations = new GeneratedOperations(http);

            gate.hold();
            try {
                // tag::client-class-future[]
                CompletableFuture<List<SearchProfileSearchProfile>> profiles = operations.searchProfileAsync("bob", InputValue.omitted());

                assertFalse(profiles.isDone());
                // end::client-class-future[]

                gate.release();
                assertEquals(List.of(new SearchProfileSearchProfile("bob", "Bob Di")), profiles.get(10, TimeUnit.SECONDS));
            } finally {
                gate.release();
            }
        }
    }

    @Test
    void aClosedClientFailsTheCallsOfTheClassBoundToIt() {
        GraphQLHttpClient.Managed http = GraphQLHttpClient.builder()
                .endpoint(URI.create(server.getURL() + "/graphql"))
                .objectMapper(mapper)
                .build();
        GeneratedOperations operations = new GeneratedOperations(http);
        http.close();

        assertThrows(IllegalStateException.class, operations::allBooks);
    }
}
