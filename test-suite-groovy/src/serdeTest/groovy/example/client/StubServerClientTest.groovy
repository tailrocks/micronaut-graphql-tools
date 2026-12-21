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

import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.testing.GraphQLStubServer
import io.micronaut.graphql.tools.client.testing.Reply
import io.micronaut.graphql.tools.client.testing.RequestMatcher
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration

class StubServerClientTest extends Specification {

    static final String ORDER = '{"order":{"id":"1"}}'

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')

    // tag::stub-junit[]
    @Shared @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    def cleanup() {
        server.reset()
    }
    // end::stub-junit[]

    private static GraphQLRequest<Map<String, Object>> getOrder(String id) {
        GraphQLRequest.builder()
                .document('query GetOrder($id: ID!) { order(id: $id) { id } }')
                .operationName('GetOrder')
                .variable('id', id)
                .build()
    }

    private static GraphQLRequest<Map<String, Object>> cancelOrder(String id) {
        GraphQLRequest.builder()
                .document('mutation CancelOrder($id: ID!) { cancelOrder(id: $id) { id } }')
                .operationName('CancelOrder')
                .variable('id', id)
                .build()
    }

    private GraphQLHttpClient.Managed newClient(Map<String, String> headers = [:]) {
        GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).sessionHeaders(headers).build()
    }

    def 'starts a stub and points the client at it'() {
        when:
        // tag::stub-start[]
        def data = GraphQLStubServer.start('/graphql', Reply.data(ORDER)).withCloseable { stub ->
            GraphQLHttpClient.builder().endpoint(stub.endpoint).objectMapper(mapper).build().withCloseable { client ->
                client.executeBlocking(getOrder('1')).dataOrThrow()
            }
        }
        // end::stub-start[]

        then:
        data == [order: [id: '1']]
    }

    def 'answers by operation'() {
        given:
        def client = newClient()

        when:
        // tag::stub-operation[]
        server.on(RequestMatcher.operation('GetOrder')).thenData(ORDER)
        server.on(RequestMatcher.operation('CancelOrder')).thenReply(Reply.error('the order has shipped'))

        def order = client.executeBlocking(getOrder('1')).dataOrThrow()
        def cancelled = client.executeBlocking(cancelOrder('1'))
        // end::stub-operation[]

        then:
        order == [order: [id: '1']]
        cancelled.errors()[0].message() == 'the order has shipped'

        cleanup:
        client.close()
    }

    def 'replies in order for a retry'() {
        given:
        def client = newClient()

        when:
        // tag::stub-sequence[]
        server.on(RequestMatcher.any()).thenReplyInOrder(
                Reply.status(503).withHeader('Retry-After', '0'),
                Reply.data(ORDER))

        client.executeBlocking(getOrder('1'))

        then:
        def busy = thrown(GraphQLTransportException)
        busy.status == 503

        when:
        def retried = client.executeBlocking(getOrder('1')).dataOrThrow()

        then:
        retried == [order: [id: '1']]
        server.requests.size() == 2
        // end::stub-sequence[]

        cleanup:
        client.close()
    }

    def 'drops the connection and refuses it'() {
        given:
        def stub = GraphQLStubServer.start('/graphql')
        def client = GraphQLHttpClient.builder().endpoint(stub.endpoint).objectMapper(mapper).build()

        when:
        // tag::stub-failure[]
        stub.replyWith(Reply.disconnect())
        client.executeBlocking(getOrder('1'))

        then:
        def dropped = thrown(GraphQLTransportException)
        dropped.status == GraphQLTransportException.NO_STATUS

        when:
        stub.stop()
        client.executeBlocking(getOrder('1'))

        then:
        thrown(GraphQLTransportException)
        // end::stub-failure[]

        cleanup:
        client.close()
        stub.close()
    }

    def 'records what the client sent'() {
        given:
        def client = newClient(['X-Tenant': 'acme'])

        when:
        // tag::stub-recorded[]
        server.replyWith(Reply.data(ORDER).withCookie('sid=one; Path=/'))
        def session = client.newSession()
        session.executeBlocking(getOrder('1'))
        session.executeBlocking(getOrder('2'))

        def requests = server.awaitRequests(2, Duration.ofSeconds(5))
        // end::stub-recorded[]

        then:
        requests[0].operationName() == 'GetOrder'
        requests[0].header('x-tenant') == 'acme'
        requests[1].variables().get('id').stringValue == '2'
        requests[0].cookie('sid') == null
        requests[1].cookie('sid') == 'one'

        cleanup:
        client.close()
    }
}
