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

import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.runtime.server.EmbeddedServer;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@MicronautTest
class DescriptorClientTest {

    @Serdeable
    record Profile(String username, String fullName) {
    }

    @Serdeable
    record SignedUp(String username, String firstName, String lastName) {
    }

    @Serdeable
    record SignUpPayload(@Nullable SignedUp data) {
    }

    @Serdeable
    record SignUpInput(String username, String password, String firstName, String lastName) {
    }

    @Serdeable
    record SearchProfileVariables(String contains) {
    }

    @Serdeable
    record SignUpVariables(SignUpInput input) {
    }

    @Serdeable
    record ProfileAddedVariables() {
    }

    @Serdeable
    record TicksVariables(int count) {
    }

    /** The request class that the generator writes for the query, with the same members. */
    static final class SearchProfile implements OperationDescriptor<SearchProfileVariables, List<Profile>> {
        static final String DOCUMENT = "query SearchProfile($contains:String!){searchProfile(contains:$contains){username fullName}}";
        static final Argument<List<Profile>> RESULT = Argument.listOf(Profile.class);

        private final SearchProfileVariables variables;

        SearchProfile(SearchProfileVariables variables) {
            this.variables = Objects.requireNonNull(variables, "variables");
        }

        @Override
        public SearchProfileVariables getVariables() {
            return variables;
        }

        @Override
        public String getName() {
            return "SearchProfile";
        }

        @Override
        public String getDocument() {
            return DOCUMENT;
        }

        @Override
        public String getHash() {
            return "0".repeat(64);
        }

        @Override
        public OperationType getKind() {
            return OperationType.QUERY;
        }

        @Override
        public Argument<List<Profile>> getResultType() {
            return RESULT;
        }

        @Override
        public @Nullable String getRootField() {
            return "searchProfile";
        }
    }

    /** The request class for the mutation. */
    static final class SignUp implements OperationDescriptor<SignUpVariables, SignUpPayload> {
        static final String DOCUMENT = "mutation SignUp($input:SignUpInput!){signUp(input:$input){data{username firstName lastName}}}";
        static final Argument<SignUpPayload> RESULT = Argument.of(SignUpPayload.class);

        private final SignUpVariables variables;

        SignUp(SignUpVariables variables) {
            this.variables = Objects.requireNonNull(variables, "variables");
        }

        @Override
        public SignUpVariables getVariables() {
            return variables;
        }

        @Override
        public String getName() {
            return "SignUp";
        }

        @Override
        public String getDocument() {
            return DOCUMENT;
        }

        @Override
        public String getHash() {
            return "1".repeat(64);
        }

        @Override
        public OperationType getKind() {
            return OperationType.MUTATION;
        }

        @Override
        public Argument<SignUpPayload> getResultType() {
            return RESULT;
        }

        @Override
        public @Nullable String getRootField() {
            return "signUp";
        }
    }

    /** The request class for a subscription: it is described and never sent by the client. */
    static final class ProfileAdded implements OperationDescriptor<ProfileAddedVariables, Profile> {
        static final Argument<Profile> RESULT = Argument.of(Profile.class);

        @Override
        public ProfileAddedVariables getVariables() {
            return new ProfileAddedVariables();
        }

        @Override
        public String getName() {
            return "ProfileAdded";
        }

        @Override
        public String getDocument() {
            return "subscription ProfileAdded{profileAdded{username fullName}}";
        }

        @Override
        public String getHash() {
            return "2".repeat(64);
        }

        @Override
        public OperationType getKind() {
            return OperationType.SUBSCRIPTION;
        }

        @Override
        public Argument<Profile> getResultType() {
            return RESULT;
        }

        @Override
        public @Nullable String getRootField() {
            return "profileAdded";
        }
    }

    /** The request class for a subscription that streams a number of ticks. */
    static final class Ticks implements OperationDescriptor<TicksVariables, Integer> {
        static final Argument<Integer> RESULT = Argument.of(Integer.class);

        private final TicksVariables variables;

        Ticks(TicksVariables variables) {
            this.variables = Objects.requireNonNull(variables, "variables");
        }

        @Override
        public TicksVariables getVariables() {
            return variables;
        }

        @Override
        public String getName() {
            return "Ticks";
        }

        @Override
        public String getDocument() {
            return "subscription Ticks($count:Int){ticks(count:$count)}";
        }

        @Override
        public String getHash() {
            return "3".repeat(64);
        }

        @Override
        public OperationType getKind() {
            return OperationType.SUBSCRIPTION;
        }

        @Override
        public Argument<Integer> getResultType() {
            return RESULT;
        }

        @Override
        public @Nullable String getRootField() {
            return "ticks";
        }
    }

    @Inject
    @GraphQLClient("/")
    GraphQLHttpClient client;

    @Inject
    ObjectMapper mapper;

    @Inject
    EmbeddedServer server;

    @Test
    void aQueryDescriptorReturnsTheTypedDataAndTheEnvelope() {
        // tag::descriptor-query[]
        GraphQLResponse<List<Profile>> response = client.executeBlocking(new SearchProfile(new SearchProfileVariables("bob")));

        assertEquals(List.of(new Profile("bob", "Bob Di")), response.dataOrThrow());
        assertEquals(200, response.httpResponse().code());
        assertEquals(List.of(), response.errors());
        // end::descriptor-query[]
        assertEquals(Map.of(), response.extensions());
    }

    @Test
    void aMutationDescriptorSendsItsVariablesAsATypedObject() {
        // tag::descriptor-mutation[]
        GraphQLResponse<SignUpPayload> response = client.executeBlocking(
                new SignUp(new SignUpVariables(new SignUpInput("nora", "secret", "Nora", "Quill"))));

        assertEquals(new SignedUp("nora", "Nora", "Quill"), response.dataOrThrow().data());
        // end::descriptor-mutation[]
        assertEquals(200, response.httpResponse().code());
    }

    @Test
    void aSubscriptionDescriptorIsDescribedAndItsPayloadsAreDecoded() {
        // tag::descriptor-subscription[]
        OperationDescriptor<ProfileAddedVariables, Profile> subscription = new ProfileAdded();
        assertEquals(OperationType.SUBSCRIPTION, subscription.getKind());

        GraphQLResponse<Profile> payload = subscription.decodePayload(mapper,
                "{\"data\":{\"profileAdded\":{\"username\":\"ann\",\"fullName\":\"Ann Lee\"}}}");

        assertEquals(new Profile("ann", "Ann Lee"), payload.data());
        // end::descriptor-subscription[]
        assertThrows(IllegalArgumentException.class, () -> client.executeBlocking(subscription));
    }

    @Test
    void aTransportOfTheConsumerPostsTheDocumentAndDecodesWithTheDescriptor() throws IOException, InterruptedException {
        // tag::own-transport[]
        SearchProfile operation = new SearchProfile(new SearchProfileVariables("bob"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(server.getURL() + "/graphql"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(operation.encodeRequest(mapper)))
                .build();

        HttpResponse<String> reply = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        GraphQLResponse<List<Profile>> response = operation.decodeResponse(mapper, reply.body());

        assertEquals(List.of(new Profile("bob", "Bob Di")), response.dataOrThrow());
        // end::own-transport[]
        assertEquals(200, reply.statusCode());
        assertNull(response.httpResponse());
    }

    @Test
    void aWebSocketOfTheConsumerRunsTheSubscriptionDescriptorAndDecodesEachPayload() throws Exception {
        // tag::own-subscription-transport[]
        Ticks operation = new Ticks(new TicksVariables(3));
        BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        StringBuilder text = new StringBuilder();
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .subprotocols("graphql-transport-ws")
                .buildAsync(URI.create("ws://localhost:" + server.getPort() + "/subscriptions"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        text.append(data);
                        if (last) {
                            frames.add(text.toString());
                            text.setLength(0);
                        }
                        webSocket.request(1);
                        return null;
                    }
                }).get(10, TimeUnit.SECONDS);

        assertEquals("graphql-transport-ws", socket.getSubprotocol());
        socket.sendText("{\"type\":\"connection_init\",\"payload\":{\"token\":\"secret\"}}", true).get(10, TimeUnit.SECONDS);
        assertEquals("connection_ack", mapper.readValue(frames.poll(10, TimeUnit.SECONDS), Map.class).get("type"));

        String request = new String(operation.encodeRequest(mapper), StandardCharsets.UTF_8);
        socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":" + request + "}", true).get(10, TimeUnit.SECONDS);

        List<Integer> ticks = new ArrayList<>();
        Map<?, ?> frame = mapper.readValue(frames.poll(10, TimeUnit.SECONDS), Map.class);
        while ("next".equals(frame.get("type"))) {
            ticks.add(operation.decodePayload(mapper, mapper.writeValueAsString(frame.get("payload"))).data());
            frame = mapper.readValue(frames.poll(10, TimeUnit.SECONDS), Map.class);
        }

        assertEquals(List.of(1, 2, 3), ticks);
        assertEquals("complete", frame.get("type"));
        // end::own-subscription-transport[]
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(10, TimeUnit.SECONDS);
        assertThrows(IllegalArgumentException.class, () -> client.executeBlocking(operation));
    }
}
