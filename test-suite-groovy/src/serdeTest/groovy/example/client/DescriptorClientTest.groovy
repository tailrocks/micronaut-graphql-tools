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

import groovy.transform.Canonical
import io.micronaut.core.annotation.Nullable
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@MicronautTest
class DescriptorClientTest extends Specification {

    @Serdeable
    @Canonical
    static class Profile {
        String username
        String fullName
    }

    @Serdeable
    @Canonical
    static class SignedUp {
        String username
        String firstName
        String lastName
    }

    @Serdeable
    @Canonical
    static class SignUpPayload {
        @Nullable SignedUp data
    }

    @Serdeable
    @Canonical
    static class SignUpInput {
        String username
        String password
        String firstName
        String lastName
    }

    @Serdeable
    @Canonical
    static class SearchProfileVariables {
        String contains
    }

    @Serdeable
    @Canonical
    static class SignUpVariables {
        SignUpInput input
    }

    @Serdeable
    @Canonical
    static class ProfileAddedVariables {
    }

    @Serdeable
    @Canonical
    static class TicksVariables {
        int count
    }

    /** The request class that the generator writes for the query, with the same members. */
    static final class SearchProfile implements OperationDescriptor<SearchProfileVariables, List<Profile>> {
        static final String DOCUMENT = 'query SearchProfile($contains:String!){searchProfile(contains:$contains){username fullName}}'
        static final Argument<List<Profile>> RESULT = Argument.listOf(Profile)

        private final SearchProfileVariables variables

        SearchProfile(SearchProfileVariables variables) {
            this.variables = variables
        }

        SearchProfileVariables getVariables() { variables }
        String getName() { 'SearchProfile' }
        String getDocument() { DOCUMENT }
        String getHash() { '0' * 64 }
        OperationType getKind() { OperationType.QUERY }
        Argument<List<Profile>> getResultType() { RESULT }
        @Nullable String getRootField() { 'searchProfile' }
    }

    /** The request class for the mutation. */
    static final class SignUp implements OperationDescriptor<SignUpVariables, SignUpPayload> {
        static final String DOCUMENT = 'mutation SignUp($input:SignUpInput!){signUp(input:$input){data{username firstName lastName}}}'
        static final Argument<SignUpPayload> RESULT = Argument.of(SignUpPayload)

        private final SignUpVariables variables

        SignUp(SignUpVariables variables) {
            this.variables = variables
        }

        SignUpVariables getVariables() { variables }
        String getName() { 'SignUp' }
        String getDocument() { DOCUMENT }
        String getHash() { '1' * 64 }
        OperationType getKind() { OperationType.MUTATION }
        Argument<SignUpPayload> getResultType() { RESULT }
        @Nullable String getRootField() { 'signUp' }
    }

    /** The request class for a subscription: it is described and never sent by the client. */
    static final class ProfileAdded implements OperationDescriptor<ProfileAddedVariables, Profile> {
        ProfileAddedVariables getVariables() { new ProfileAddedVariables() }
        String getName() { 'ProfileAdded' }
        String getDocument() { 'subscription ProfileAdded{profileAdded{username fullName}}' }
        String getHash() { '2' * 64 }
        OperationType getKind() { OperationType.SUBSCRIPTION }
        Argument<Profile> getResultType() { Argument.of(Profile) }
        @Nullable String getRootField() { 'profileAdded' }
    }

    /** The request class for a subscription that streams a number of ticks. */
    static final class Ticks implements OperationDescriptor<TicksVariables, Integer> {
        private final TicksVariables variables

        Ticks(TicksVariables variables) {
            this.variables = variables
        }

        TicksVariables getVariables() { variables }
        String getName() { 'Ticks' }
        String getDocument() { 'subscription Ticks($count:Int){ticks(count:$count)}' }
        String getHash() { '3' * 64 }
        OperationType getKind() { OperationType.SUBSCRIPTION }
        Argument<Integer> getResultType() { Argument.of(Integer) }
        @Nullable String getRootField() { 'ticks' }
    }

    @Inject
    @GraphQLClient('/')
    GraphQLHttpClient client

    @Inject
    ObjectMapper mapper

    @Inject
    EmbeddedServer server

    def 'a query descriptor returns the typed data and the envelope'() {
        expect:
        // tag::descriptor-query[]
        GraphQLResponse<List<Profile>> response = client.executeBlocking(new SearchProfile(new SearchProfileVariables('bob')))

        response.dataOrThrow() == [new Profile('bob', 'Bob Di')]
        response.httpResponse().code() == 200
        response.errors() == []
        // end::descriptor-query[]
        response.extensions() == [:]
    }

    def 'a mutation descriptor sends its variables as a typed object'() {
        expect:
        // tag::descriptor-mutation[]
        GraphQLResponse<SignUpPayload> response = client.executeBlocking(
                new SignUp(new SignUpVariables(new SignUpInput('nora', 'secret', 'Nora', 'Quill'))))

        response.dataOrThrow().data == new SignedUp('nora', 'Nora', 'Quill')
        // end::descriptor-mutation[]
        response.httpResponse().code() == 200
    }

    def 'a subscription descriptor is described and its payloads are decoded'() {
        expect:
        // tag::descriptor-subscription[]
        OperationDescriptor<ProfileAddedVariables, Profile> subscription = new ProfileAdded()
        GraphQLResponse<Profile> payload = subscription.decodePayload(mapper,
                '{"data":{"profileAdded":{"username":"ann","fullName":"Ann Lee"}}}')

        subscription.kind == OperationType.SUBSCRIPTION
        payload.data() == new Profile('ann', 'Ann Lee')
        // end::descriptor-subscription[]
    }

    def 'a subscription descriptor is not sent over HTTP'() {
        when:
        client.executeBlocking(new ProfileAdded())

        then:
        thrown(IllegalArgumentException)
    }

    def 'a transport of the consumer posts the document and decodes with the descriptor'() {
        expect:
        // tag::own-transport[]
        SearchProfile operation = new SearchProfile(new SearchProfileVariables('bob'))
        HttpRequest request = HttpRequest.newBuilder(URI.create("${server.URL}/graphql"))
                .header('Content-Type', 'application/json')
                .POST(HttpRequest.BodyPublishers.ofByteArray(operation.encodeRequest(mapper)))
                .build()

        HttpResponse<String> reply = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        GraphQLResponse<List<Profile>> response = operation.decodeResponse(mapper, reply.body())

        response.dataOrThrow() == [new Profile('bob', 'Bob Di')]
        // end::own-transport[]
        reply.statusCode() == 200
        response.httpResponse() == null
    }

    def 'a web socket of the consumer runs the subscription descriptor and decodes each payload'() {
        when:
        // tag::own-subscription-transport[]
        Ticks operation = new Ticks(new TicksVariables(3))
        def frames = new LinkedBlockingQueue<String>()
        def text = new StringBuilder()
        WebSocket socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .subprotocols('graphql-transport-ws')
                .buildAsync(URI.create("ws://localhost:${server.port}/subscriptions"), new WebSocket.Listener() {
                    @Override
                    CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        text.append(data)
                        if (last) {
                            frames.add(text.toString())
                            text.setLength(0)
                        }
                        webSocket.request(1)
                        null
                    }
                }).get(10, TimeUnit.SECONDS)

        socket.sendText('{"type":"connection_init","payload":{"token":"secret"}}', true).get(10, TimeUnit.SECONDS)
        def ack = mapper.readValue(frames.poll(10, TimeUnit.SECONDS), Map)

        String request = new String(operation.encodeRequest(mapper), 'UTF-8')
        socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":${request}}".toString(), true).get(10, TimeUnit.SECONDS)

        List<Integer> ticks = []
        def frame = mapper.readValue(frames.poll(10, TimeUnit.SECONDS), Map)
        while (frame.type == 'next') {
            ticks << operation.decodePayload(mapper, mapper.writeValueAsString(frame.payload)).data()
            frame = mapper.readValue(frames.poll(10, TimeUnit.SECONDS), Map)
        }

        then:
        socket.subprotocol == 'graphql-transport-ws'
        ack.type == 'connection_ack'
        ticks == [1, 2, 3]
        frame.type == 'complete'
        // end::own-subscription-transport[]

        cleanup:
        socket?.sendClose(WebSocket.NORMAL_CLOSURE, '')?.get(10, TimeUnit.SECONDS)
    }

    def 'a subscription descriptor of ticks is not sent over HTTP either'() {
        when:
        client.executeBlocking(new Ticks(new TicksVariables(3)))

        then:
        thrown(IllegalArgumentException)
    }
}
