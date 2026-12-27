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

import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.graphql.tools.client.testing.GraphQLStubServer;
import io.micronaut.graphql.tools.client.testing.RecordedRequest;
import io.micronaut.graphql.tools.client.testing.Reply;
import io.micronaut.graphql.tools.client.testing.RequestMatcher;
import io.micronaut.graphql.tools.client.testing.WireAssertions;
import io.micronaut.graphql.tools.client.testing.junit.GraphQLStubExtension;
import io.micronaut.serde.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StubServerClientTest {

    private static final ObjectMapper.CloseableObjectMapper MAPPER = ObjectMapper.create(Map.of(), "io.micronaut.graphql.tools.client");

    private static final String ORDER = "{\"order\":{\"id\":\"1\"}}";

    // tag::stub-junit[]
    @RegisterExtension
    static final GraphQLStubExtension stub = GraphQLStubExtension.forEndpoint("/graphql");
    // end::stub-junit[]

    @AfterAll
    static void closeTheMapper() {
        MAPPER.close();
    }

    private static GraphQLRequest<Map<String, Object>> getOrder(String id) {
        return GraphQLRequest.builder()
                .document("query GetOrder($id: ID!) { order(id: $id) { id } }")
                .operationName("GetOrder")
                .variable("id", id)
                .build();
    }

    private static GraphQLRequest<Map<String, Object>> cancelOrder(String id) {
        return GraphQLRequest.builder()
                .document("mutation CancelOrder($id: ID!) { cancelOrder(id: $id) { id } }")
                .operationName("CancelOrder")
                .variable("id", id)
                .build();
    }

    @Test
    void startsAStubAndPointsTheClientAtIt() {
        // tag::stub-start[]
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql", Reply.data(ORDER));
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            GraphQLResponse<Map<String, Object>> response = client.executeBlocking(getOrder("1"));

            assertEquals(Map.of("order", Map.of("id", "1")), response.dataOrThrow());
        }
        // end::stub-start[]
    }

    @Test
    void answersByOperation() {
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql");
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            // tag::stub-operation[]
            server.on(RequestMatcher.operation("GetOrder")).thenData(ORDER);
            server.on(RequestMatcher.operation("CancelOrder")).thenReply(Reply.error("the order has shipped"));

            assertEquals(Map.of("order", Map.of("id", "1")), client.executeBlocking(getOrder("1")).dataOrThrow());
            assertEquals("the order has shipped", client.executeBlocking(cancelOrder("1")).errors().get(0).message());
            // end::stub-operation[]
        }
    }

    @Test
    void repliesInOrderForARetry() {
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql");
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            // tag::stub-sequence[]
            server.on(RequestMatcher.any()).thenReplyInOrder(
                    Reply.status(503).withHeader("Retry-After", "0"),
                    Reply.data(ORDER));

            GraphQLTransportException busy = assertThrows(GraphQLTransportException.class, () -> client.executeBlocking(getOrder("1")));
            assertEquals(503, busy.getStatus());
            assertEquals(Map.of("order", Map.of("id", "1")), client.executeBlocking(getOrder("1")).dataOrThrow());
            assertEquals(2, server.getRequests().size());
            // end::stub-sequence[]
        }
    }

    @Test
    void dropsTheConnectionAndRefusesIt() {
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql");
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            // tag::stub-failure[]
            server.replyWith(Reply.disconnect());
            GraphQLTransportException dropped = assertThrows(GraphQLTransportException.class, () -> client.executeBlocking(getOrder("1")));
            assertEquals(GraphQLTransportException.NO_STATUS, dropped.getStatus());

            server.stop();
            assertThrows(GraphQLTransportException.class, () -> client.executeBlocking(getOrder("1")));
            // end::stub-failure[]
        }
    }

    @Test
    void recordsWhatTheClientSent() {
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql");
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .sessionHeaders(Map.of("X-Tenant", "acme"))
                     .build()) {
            // tag::stub-recorded[]
            server.replyWith(Reply.data(ORDER).withCookie("sid=one; Path=/"));
            GraphQLSession session = client.newSession();
            session.executeBlocking(getOrder("1"));
            session.executeBlocking(getOrder("2"));

            List<RecordedRequest> requests = server.awaitRequests(2, Duration.ofSeconds(5));
            assertEquals("GetOrder", requests.get(0).operationName());
            assertEquals("acme", requests.get(0).header("x-tenant"));
            assertEquals("2", requests.get(1).variables().get("id").getStringValue());
            assertNull(requests.get(0).cookie("sid"));
            assertEquals("one", requests.get(1).cookie("sid"));
            // end::stub-recorded[]
        }
    }

    @Test
    void leavesOutAnOmittedMapEntryAndSendsAnExplicitNull() {
        try (GraphQLStubServer server = GraphQLStubServer.start("/graphql", Reply.data(ORDER));
             GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                     .endpoint(server.getEndpoint())
                     .objectMapper(MAPPER)
                     .build()) {
            client.executeBlocking(GraphQLRequest.builder()
                    .document("query FindOrder($filter: OrderFilter) { order(filter: $filter) { id } }")
                    .variable("filter", Map.of(
                            "id", InputValue.of("1"),
                            "note", InputValue.nullValue(),
                            "status", InputValue.omitted(),
                            "nested", Map.of("status", InputValue.omitted())))
                    .build());

            WireAssertions.assertVariables(server.getOnlyRequest(), "{\"filter\":{\"id\":\"1\",\"note\":null,\"nested\":{}}}");
        }
    }

    // tag::stub-junit[]
    @Test
    void injectsTheServerOfTheClass(GraphQLStubServer server) {
        server.replyWith(Reply.data(ORDER));
        try (GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(server.getEndpoint())
                .objectMapper(MAPPER)
                .build()) {
            client.executeBlocking(getOrder("1"));

            assertEquals("/graphql", server.getOnlyRequest().path());
        }
    }
    // end::stub-junit[]
}
