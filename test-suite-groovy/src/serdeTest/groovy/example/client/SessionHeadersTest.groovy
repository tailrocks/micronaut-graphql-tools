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

import com.sun.net.httpserver.HttpServer
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import spock.lang.Specification

@MicronautTest
class SessionHeadersTest extends Specification implements TestPropertyProvider {

    static HttpServer server
    static volatile Map<String, String> received = [:]

    @Inject
    @GraphQLClient('session-headers')
    GraphQLHttpClient client

    @Override
    Map<String, String> getProperties() {
        if (server != null) {
            return props()
        }
        server = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
        server.createContext('/') { exchange ->
            Map<String, String> headers = [:]
            exchange.requestHeaders.each { name, values -> headers[name.toLowerCase(Locale.ROOT)] = values[0] }
            received = headers
            byte[] bytes = '{"data":{"a":1}}'.getBytes('UTF-8')
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, bytes.length)
            exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        props()
    }

    private static Map<String, String> props() {
        ['micronaut.server.port': '-1', 'micronaut.http.services.session-headers.url': "http://localhost:${server.address.port}".toString()]
    }

    def cleanupSpec() {
        server?.stop(0)
    }

    private Map<String, String> sentBy(GraphQLSession session) {
        session.executeBlocking(GraphQLRequest.builder().document('{ a }').build())
        received
    }

    def 'a live session changes its headers and the next call sends them'() {
        when:
        // tag::session-headers[]
        GraphQLSession session = client.newSession(['X-Tenant': 'books'])

        session.setHeader('Authorization', 'Bearer login-token') // for example the token that a login returned
        session.setHeader('X-Tenant', 'films')                   // replaces the header of the same name
        Map<String, String> sent = sentBy(session)               // a call that sends both headers

        session.setHeader('Authorization', null)                 // null removes a header
        Map<String, String> headers = session.headers            // a snapshot of what the next call sends: [X-Tenant:films]
        // end::session-headers[]

        then:
        sent['authorization'] == 'Bearer login-token'
        sent['x-tenant'] == 'films'
        headers == ['X-Tenant': 'films']
        sentBy(session)['authorization'] == null
        sentBy(client.newSession(['X-Tenant': 'books']))['x-tenant'] == 'books'
    }

    def 'the cookie header is the one that the next call sends'() {
        given:
        def session = client.newSession()

        expect:
        session.cookieHeader() == null

        when:
        // tag::cookie-header[]
        session.addCookie(GraphQLSession.Cookie.of('sid', 'abc'))
        session.addCookie(GraphQLSession.Cookie.of('scoped', '1', '/graphql'))
        session.addCookie(GraphQLSession.Cookie.of('elsewhere', '2', '/other'))

        String cookie = session.cookieHeader() // the cookies that match the endpoint, longest path first: scoped=1; sid=abc
        // end::cookie-header[]

        then:
        cookie == 'scoped=1; sid=abc'
        sentBy(session)['cookie'] == cookie
    }

    def 'a header that a request cannot carry is refused and changes nothing'() {
        given:
        def session = client.newSession(['X-Tenant': 'books'])

        when:
        session.setHeader(name, value)

        then:
        thrown(IllegalArgumentException)
        session.headers == ['X-Tenant': 'books']

        where:
        name           | value
        'X Tenant'     | 'films'
        'Content-Type' | 'text/plain'
        'Cookie'       | 'sid=abc'
        'X-Tenant'     | 'films\r\nX-Injected: 1'
    }
}
