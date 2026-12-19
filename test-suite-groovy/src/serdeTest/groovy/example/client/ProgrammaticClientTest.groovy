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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.http.HttpRequest
import io.micronaut.http.client.DefaultHttpClientConfiguration
import io.micronaut.http.client.HttpClient
import io.micronaut.serde.ObjectMapper
import spock.lang.Specification

import java.net.InetSocketAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

class ProgrammaticClientTest extends Specification {

    def 'programmatic clients use independent endpoints and session state'() {
        given:
        LoopbackServer firstServer = null
        LoopbackServer secondServer = null
        HttpClient borrowedTransport = null
        ObjectMapper.CloseableObjectMapper mapper = null
        GraphQLHttpClient.Managed firstClient = null
        GraphQLHttpClient.Managed secondClient = null
        String phase = 'creating loopback servers'

        try {
            firstServer = new LoopbackServer('first', '/api/v1/graphql')
            secondServer = new LoopbackServer('second', '/other/graphql')
            borrowedTransport = HttpClient.create(firstServer.endpoint.resolve('/').toURL())
            URI firstEndpoint = firstServer.endpoint
            URI secondEndpoint = secondServer.endpoint
            assert firstEndpoint != secondEndpoint
            assert firstEndpoint.path != '/'
            assert secondEndpoint.path != '/'

            // tag::programmatic-client[]
            mapper = ObjectMapper.create(Map.of(), 'io.micronaut.graphql.tools.client')
            firstClient = GraphQLHttpClient.builder()
                    .endpoint(firstEndpoint)
                    .objectMapper(mapper)
                    .httpClient(borrowedTransport)
                    .sessionHeaders([ 'X-Client': 'programmatic', 'X-Mode': 'default' ])
                    .build()
            GraphQLSession firstSession = firstClient.newSession([ 'x-mode': 'first', 'X-Session': 'alpha' ])
            GraphQLSession secondSession = firstClient.newSession([ 'X-Session': 'beta' ])

            secondClient = GraphQLHttpClient.builder()
                    .endpoint(secondEndpoint)
                    .objectMapper(mapper)
                    .sessionHeaders([ 'X-Client': 'other', 'X-Mode': 'second', 'X-Session': 'other' ])
                    .build()
            GraphQLSession otherEndpointSession = secondClient.newSession()
            // end::programmatic-client[]

            GraphQLRequest<Map<String, Object>> read = GraphQLRequest.builder()
                    .document('query Read { endpoint client mode session cookie }')
                    .build()
            GraphQLRequest<Map<String, Object>> change = GraphQLRequest.builder()
                    .document('mutation Change { changed }')
                    .operationType(OperationType.MUTATION)
                    .build()
            GraphQLRequest<Map<String, Object>> partial = GraphQLRequest.builder().document('query Partial { available }').build()

            phase = 'first session initial query'
            Map<String, Object> first = firstSession.executeBlocking(read).dataOrThrow()
            phase = 'second session initial query'
            Map<String, Object> second = secondSession.executeBlocking(read).dataOrThrow()
            phase = 'first session cookie query'
            Map<String, Object> firstAgain = firstSession.executeBlocking(read).dataOrThrow()
            phase = 'second session cookie query'
            Map<String, Object> secondAgain = secondSession.executeBlocking(read).dataOrThrow()
            phase = 'second endpoint initial query'
            Map<String, Object> otherEndpoint = otherEndpointSession.executeBlocking(read).dataOrThrow()
            phase = 'second endpoint cookie query'
            Map<String, Object> otherEndpointAgain = otherEndpointSession.executeBlocking(read).dataOrThrow()

            assert first.endpoint == 'first'
            assert first.client == 'programmatic'
            assert first.mode == 'first'
            assert first.session == 'alpha'
            assert first.cookie == null
            assert second.endpoint == 'first'
            assert second.mode == 'default'
            assert second.session == 'beta'
            assert second.cookie == null
            assert firstAgain.cookie == 'session=alpha'
            assert secondAgain.cookie == 'session=beta'
            assert otherEndpoint.endpoint == 'second'
            assert otherEndpoint.mode == 'second'
            assert otherEndpoint.cookie == null
            assert otherEndpointAgain.cookie == 'session=other'

            phase = 'mutation request'
            assert firstClient.executeBlocking(change).dataOrThrow() == [changed: true]
            phase = 'partial-data request'
            def partialResponse = firstClient.executeBlocking(partial)
            assert partialResponse.httpResponse().code() == 502
            assert partialResponse.data().available == 'partial'
            assert partialResponse.errors().first().message() == 'field unavailable'
            assert partialResponse.errors().first().path() == ['available']

            assert secondServer.requests*.path == ['/other/graphql'] * 2
            assert firstServer.requests[0].mode == 'first'
            assert firstServer.requests[1].mode == 'default'
            assert firstServer.requests[2].cookie == 'session=alpha'
            assert firstServer.requests[3].cookie == 'session=beta'
            assert secondServer.requests[1].cookie == 'session=other'

            firstClient.close()
            phase = 'borrowed transport after client close'
            assert borrowedTransport.toBlocking().exchange(HttpRequest.GET(firstEndpoint), String).status.code == 200
            assert firstServer.requests*.path == ['/api/v1/graphql'] * 7
        } catch (Throwable failure) {
            throw new AssertionError("${phase}; first endpoint requests=${firstServer?.requests}, first endpoint failures=${firstServer?.failures}, second endpoint requests=${secondServer?.requests}, second endpoint failures=${secondServer?.failures}", failure)
        } finally {
            // tag::programmatic-close[]
            firstClient?.close()
            secondClient?.close()
            // end::programmatic-close[]
            borrowedTransport?.close()
            mapper?.close()
            firstServer?.close()
            secondServer?.close()
        }
    }

    def 'a client owns the transport that it builds from a configuration'() {
        given:
        LoopbackServer server = new LoopbackServer('configured', '/graphql')
        ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), 'io.micronaut.graphql.tools.client')
        URI endpoint = server.endpoint

        // tag::programmatic-configuration[]
        DefaultHttpClientConfiguration configuration = new DefaultHttpClientConfiguration()
        configuration.setReadTimeout(Duration.ofSeconds(5))
        configuration.setExceptionOnErrorStatus(false)
        configuration.setFollowRedirects(false)

        GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(endpoint)
                .objectMapper(mapper)
                .httpClientConfiguration(configuration)
                .build()
        // end::programmatic-configuration[]

        when:
        Map<String, Object> read = client.executeBlocking(GraphQLRequest.builder().document('query Read { endpoint }').build()).dataOrThrow()
        def partial = client.executeBlocking(GraphQLRequest.builder().document('query Partial { available }').build())

        then:
        read.endpoint == 'configured'
        partial.httpResponse().code() == 502

        cleanup:
        client?.close()
        mapper?.close()
        server?.close()
    }

    def 'a builder rejects a transport together with a configuration'() {
        given:
        ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), 'io.micronaut.graphql.tools.client')
        HttpClient transport = HttpClient.create(URI.create('http://localhost/').toURL())

        when:
        GraphQLHttpClient.builder().endpoint(URI.create('http://localhost/graphql')).objectMapper(mapper)
                .httpClient(transport).httpClientConfiguration(new DefaultHttpClientConfiguration()).build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message.startsWith('Set either httpClient or httpClientConfiguration')

        cleanup:
        transport?.close()
        mapper?.close()
    }

    def 'a builder without an endpoint fails naming the endpoint setting'() {
        when:
        GraphQLHttpClient.builder().build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message == 'The endpoint setting is required to build a GraphQLHttpClient'
    }

    def 'a builder without an object mapper fails naming the objectMapper setting'() {
        when:
        GraphQLHttpClient.builder().endpoint(URI.create('http://localhost/graphql')).build()

        then:
        def failure = thrown(IllegalStateException)
        failure.message == 'The objectMapper setting is required to build a GraphQLHttpClient'
    }

    def 'a relative builder endpoint fails naming the endpoint setting'() {
        given:
        ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create(Map.of(), 'io.micronaut.graphql.tools.client')

        when:
        GraphQLHttpClient.builder().endpoint(URI.create('/graphql')).objectMapper(mapper).build()

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message == 'The endpoint setting must be an absolute HTTP(S) URI with a host and no query or fragment'

        cleanup:
        mapper?.close()
    }

    private static final class LoopbackServer implements AutoCloseable {

        private final String name
        private final String path
        private final HttpServer server
        private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>()
        private final List<String> failures = new CopyOnWriteArrayList<>()

        private LoopbackServer(String name, String path) {
            this.name = name
            this.path = path
            this.server = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
            this.server.createContext(path) { HttpExchange exchange -> handle(exchange) }
            this.server.start()
        }

        private URI getEndpoint() {
            URI.create("http://localhost:${server.address.port}${path}")
        }

        private List<Map<String, String>> getRequests() {
            List.copyOf(requests)
        }

        private List<String> getFailures() {
            List.copyOf(failures)
        }

        private void handle(HttpExchange exchange) {
            try {
                String requestBody = new String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8)
                String client = exchange.requestHeaders.getFirst('X-Client')
                String mode = exchange.requestHeaders.getFirst('X-Mode')
                String session = exchange.requestHeaders.getFirst('X-Session')
                String cookie = exchange.requestHeaders.getFirst('Cookie')
                requests.add([path: exchange.requestURI.path, client: client, mode: mode, session: session, cookie: cookie])

                int status = requestBody.contains('query Partial') ? 502 : 200
                if (session != null) {
                    exchange.responseHeaders.add('Set-Cookie', "session=${session}; Path=/")
                }
                String json
                if (requestBody.contains('query Partial')) {
                    json = '{"data":{"available":"partial"},"errors":[{"message":"field unavailable","path":["available"]}]}'
                } else if (requestBody.contains('mutation Change')) {
                    json = '{"data":{"changed":true}}'
                } else {
                    json = '{"data":{"endpoint":' + jsonString(name) +
                            ',"client":' + jsonString(client) + ',"mode":' + jsonString(mode) +
                            ',"session":' + jsonString(session) + ',"cookie":' + jsonString(cookie) + '}}'
                }
                byte[] response = json.getBytes(StandardCharsets.UTF_8)
                exchange.responseHeaders.set('Content-Type', 'application/json')
                exchange.sendResponseHeaders(status, response.length)
                exchange.responseBody.write(response)
            } catch (Throwable failure) {
                failures.add("${failure.class.simpleName}: ${failure.message}")
                throw failure
            } finally {
                exchange.close()
            }
        }

        private static String jsonString(String value) {
            value == null ? 'null' : '"' + value + '"'
        }

        @Override
        void close() {
            server.stop(0)
        }
    }
}
