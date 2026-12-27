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

import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import io.micronaut.serde.annotation.Serdeable
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@MicronautTest
class DescriptorClientTest(
    @GraphQLClient("/") private val client: GraphQLHttpClient,
    private val mapper: ObjectMapper,
    private val server: EmbeddedServer
) {

    @Serdeable
    data class Profile(val username: String, val fullName: String)

    @Serdeable
    data class SignedUp(val username: String, val firstName: String, val lastName: String)

    @Serdeable
    data class SignUpPayload(val data: SignedUp?)

    @Serdeable
    data class SignUpInput(val username: String, val password: String, val firstName: String, val lastName: String)

    @Serdeable
    data class SearchProfileVariables(val contains: String)

    @Serdeable
    data class SignUpVariables(val input: SignUpInput)

    @Serdeable
    class ProfileAddedVariables

    @Serdeable
    data class TicksVariables(val count: Int)

    /** The request class that the generator writes for the query, with the same members. */
    class SearchProfile(private val variables: SearchProfileVariables) : OperationDescriptor<SearchProfileVariables, List<Profile>> {
        override fun getVariables() = variables
        override fun getName() = "SearchProfile"
        override fun getDocument() = DOCUMENT
        override fun getHash() = "0".repeat(64)
        override fun getKind() = OperationType.QUERY
        override fun getResultType(): Argument<List<Profile>> = RESULT
        override fun getRootField(): String? = "searchProfile"

        companion object {
            const val DOCUMENT = "query SearchProfile(\$contains:String!){searchProfile(contains:\$contains){username fullName}}"
            val RESULT: Argument<List<Profile>> = Argument.listOf(Profile::class.java)
        }
    }

    /** The request class for the mutation. */
    class SignUp(private val variables: SignUpVariables) : OperationDescriptor<SignUpVariables, SignUpPayload> {
        override fun getVariables() = variables
        override fun getName() = "SignUp"
        override fun getDocument() = DOCUMENT
        override fun getHash() = "1".repeat(64)
        override fun getKind() = OperationType.MUTATION
        override fun getResultType(): Argument<SignUpPayload> = RESULT
        override fun getRootField(): String? = "signUp"

        companion object {
            const val DOCUMENT = "mutation SignUp(\$input:SignUpInput!){signUp(input:\$input){data{username firstName lastName}}}"
            val RESULT: Argument<SignUpPayload> = Argument.of(SignUpPayload::class.java)
        }
    }

    /** The request class for a subscription: it is described and never sent by the client. */
    class ProfileAdded : OperationDescriptor<ProfileAddedVariables, Profile> {
        override fun getVariables() = ProfileAddedVariables()
        override fun getName() = "ProfileAdded"
        override fun getDocument() = "subscription ProfileAdded{profileAdded{username fullName}}"
        override fun getHash() = "2".repeat(64)
        override fun getKind() = OperationType.SUBSCRIPTION
        override fun getResultType(): Argument<Profile> = Argument.of(Profile::class.java)
        override fun getRootField(): String? = "profileAdded"
    }

    /** The request class for a subscription that streams a number of ticks. */
    class Ticks(private val variables: TicksVariables) : OperationDescriptor<TicksVariables, Int> {
        override fun getVariables() = variables
        override fun getName() = "Ticks"
        override fun getDocument() = "subscription Ticks(\$count:Int){ticks(count:\$count)}"
        override fun getHash() = "3".repeat(64)
        override fun getKind() = OperationType.SUBSCRIPTION
        override fun getResultType(): Argument<Int> = Argument.of(Int::class.javaObjectType)
        override fun getRootField(): String? = "ticks"
    }

    @Test
    fun aQueryDescriptorReturnsTheTypedDataAndTheEnvelope() {
        // tag::descriptor-query[]
        val response = client.executeBlocking(SearchProfile(SearchProfileVariables("bob")))

        assertEquals(listOf(Profile("bob", "Bob Di")), response.dataOrThrow())
        assertEquals(200, response.httpResponse()!!.code())
        assertEquals(listOf<Any>(), response.errors())
        // end::descriptor-query[]
        assertEquals(mapOf<String, Any>(), response.extensions())
    }

    @Test
    fun aMutationDescriptorSendsItsVariablesAsATypedObject() {
        // tag::descriptor-mutation[]
        val response = client.executeBlocking(SignUp(SignUpVariables(SignUpInput("nora", "secret", "Nora", "Quill"))))

        assertEquals(SignedUp("nora", "Nora", "Quill"), response.dataOrThrow()!!.data)
        // end::descriptor-mutation[]
        assertEquals(200, response.httpResponse()!!.code())
    }

    @Test
    fun aSubscriptionDescriptorIsDescribedAndItsPayloadsAreDecoded() {
        // tag::descriptor-subscription[]
        val subscription: OperationDescriptor<ProfileAddedVariables, Profile> = ProfileAdded()
        assertEquals(OperationType.SUBSCRIPTION, subscription.kind)

        val payload = subscription.decodePayload(
            mapper,
            "{\"data\":{\"profileAdded\":{\"username\":\"ann\",\"fullName\":\"Ann Lee\"}}}"
        )

        assertEquals(Profile("ann", "Ann Lee"), payload.data())
        // end::descriptor-subscription[]
        assertThrows(IllegalArgumentException::class.java) { client.executeBlocking(subscription) }
    }

    @Test
    fun aTransportOfTheConsumerPostsTheDocumentAndDecodesWithTheDescriptor() {
        // tag::own-transport[]
        val operation = SearchProfile(SearchProfileVariables("bob"))
        val request = HttpRequest.newBuilder(URI.create(server.url.toString() + "/graphql"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(operation.encodeRequest(mapper)))
            .build()

        val reply = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        val response = operation.decodeResponse(mapper, reply.body())

        assertEquals(listOf(Profile("bob", "Bob Di")), response.dataOrThrow())
        // end::own-transport[]
        assertEquals(200, reply.statusCode())
        assertNull(response.httpResponse())
    }

    @Test
    fun aWebSocketOfTheConsumerRunsTheSubscriptionDescriptorAndDecodesEachPayload() {
        // tag::own-subscription-transport[]
        val operation = Ticks(TicksVariables(3))
        val frames = LinkedBlockingQueue<String>()
        val text = StringBuilder()
        val socket = HttpClient.newHttpClient().newWebSocketBuilder()
            .subprotocols("graphql-transport-ws")
            .buildAsync(URI.create("ws://localhost:${server.port}/subscriptions"), object : WebSocket.Listener {
                override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                    text.append(data)
                    if (last) {
                        frames.add(text.toString())
                        text.setLength(0)
                    }
                    webSocket.request(1)
                    return null
                }
            }).get(10, TimeUnit.SECONDS)

        assertEquals("graphql-transport-ws", socket.subprotocol)
        socket.sendText("{\"type\":\"connection_init\",\"payload\":{\"token\":\"secret\"}}", true).get(10, TimeUnit.SECONDS)
        assertEquals("connection_ack", readFrame(mapper, frames.poll(10, TimeUnit.SECONDS))["type"])

        val request = String(operation.encodeRequest(mapper), Charsets.UTF_8)
        socket.sendText("{\"id\":\"1\",\"type\":\"subscribe\",\"payload\":$request}", true).get(10, TimeUnit.SECONDS)

        val ticks = mutableListOf<Int>()
        var frame = readFrame(mapper, frames.poll(10, TimeUnit.SECONDS))
        while (frame["type"] == "next") {
            ticks.add(operation.decodePayload(mapper, mapper.writeValueAsString(frame["payload"])).requireData())
            frame = readFrame(mapper, frames.poll(10, TimeUnit.SECONDS))
        }

        assertEquals(listOf(1, 2, 3), ticks)
        assertEquals("complete", frame["type"])
        // end::own-subscription-transport[]
        socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(10, TimeUnit.SECONDS)
        assertThrows(IllegalArgumentException::class.java) { client.executeBlocking(operation) }
    }
}

// the Serde mapper reads a frame as a nullable map of unknown key and value types
@Suppress("UNCHECKED_CAST")
private fun readFrame(mapper: ObjectMapper, text: String?): Map<String, Any?> =
    checkNotNull(mapper.readValue(checkNotNull(text), Map::class.java)) as Map<String, Any?>
