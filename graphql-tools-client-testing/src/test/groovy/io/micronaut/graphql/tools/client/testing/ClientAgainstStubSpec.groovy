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
package io.micronaut.graphql.tools.client.testing

import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration

import static io.micronaut.graphql.tools.client.testing.RequestMatcher.operation

/** The end-to-end check: the real GraphQLHttpClient of the library, built the documented way, against the stub. */
class ClientAgainstStubSpec extends Specification {

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')
    @AutoCleanup GraphQLHttpClient.Managed client = GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build()

    private static GraphQLRequest<Map<String, Object>> getOrder(String id = '1') {
        GraphQLRequest.builder().document('query GetOrder($id: ID!) { order(id: $id) { id } }').operationName('GetOrder').variable('id', id).build()
    }

    void "the client sends the operation that the stub records, and decodes the stubbed data"() {
        given:
        server.on(operation('GetOrder')).thenData('{"order":{"id":"1"}}')

        when:
        def response = client.executeBlocking(getOrder())
        def request = server.onlyRequest

        then:
        response.dataOrThrow() == [order: [id: '1']]
        request.method == 'POST'
        request.path == '/graphql'
        request.operationName == 'GetOrder'
        request.query.contains('order(id: $id)')
        request.variables.get('id').stringValue == '1'
        request.header('content-type').startsWith('application/json')
        RequestMatcher.variables('{"id":"1"}').matches(request)
    }

    void "a reply in order of a 503 and then data is a failed call and a call that succeeds"() {
        given:
        server.on(RequestMatcher.any()).thenReplyInOrder(Reply.status(503).withHeader('Retry-After', '0'), Reply.data('{"ok":true}'))

        when:
        client.executeBlocking(getOrder())

        then:
        def failure = thrown(GraphQLTransportException)
        failure.status == 503

        when:
        def response = client.executeBlocking(getOrder())

        then:
        response.dataOrThrow() == [ok: true]
        server.requests.size() == 2
    }

    void "a dropped connection and a stopped server are transport failures without a status"() {
        given:
        server.replyWith(Reply.disconnect())

        when:
        client.executeBlocking(getOrder())

        then:
        def dropped = thrown(GraphQLTransportException)
        dropped.status == GraphQLTransportException.NO_STATUS
        server.requests.size() == 1

        when:
        server.stop()
        client.executeBlocking(getOrder())

        then:
        def refused = thrown(GraphQLTransportException)
        refused.status == GraphQLTransportException.NO_STATUS
        server.requests.size() == 1
    }

    void "a client that adds a prefix to the endpoint is answered 404 and the request is recorded"() {
        given:
        server.replyWith(Reply.data('{}'))
        def prefixed = GraphQLHttpClient.builder().endpoint(URI.create(server.baseUri.toString() + '/api/graphql')).objectMapper(mapper).build()

        when:
        prefixed.executeBlocking(getOrder())

        then:
        def failure = thrown(GraphQLTransportException)
        failure.status == 404
        server.onlyRequest.path == '/api/graphql'

        cleanup:
        prefixed.close()
    }

    void "a session sends back the cookie that the stub set, and the stub records it"() {
        given:
        server.on(operation('GetOrder')).thenReply(Reply.data('{"order":{"id":"1"}}').withCookie('sid=one; Path=/; Max-Age=60'))
        def session = client.newSession()

        when:
        session.executeBlocking(getOrder())
        session.executeBlocking(getOrder())

        then:
        server.requests*.cookie('sid') == [null, 'one']
        server.requests[1].cookies == [new RecordedRequest.Cookie('sid', 'one')]
    }

    void "a reply that is later than the client's timeout is a timeout"() {
        given:
        server.replyWith(Reply.data('{}').after(Duration.ofSeconds(3)))
        def configuration = new io.micronaut.http.client.DefaultHttpClientConfiguration()
        configuration.readTimeout = Duration.ofMillis(300)
        def impatient = GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).httpClientConfiguration(configuration).build()

        when:
        impatient.executeBlocking(getOrder())

        then:
        def failure = thrown(GraphQLTransportException)
        failure.code == GraphQLTransportException.TIMEOUT_CODE

        cleanup:
        impatient.close()
    }
}
