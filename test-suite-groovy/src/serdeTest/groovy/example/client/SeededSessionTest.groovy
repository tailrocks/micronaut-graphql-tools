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
class SeededSessionTest extends Specification implements TestPropertyProvider {

    static HttpServer server
    static volatile String received
    static volatile String setCookie

    @Inject
    @GraphQLClient('seeded')
    GraphQLHttpClient client

    @Override
    Map<String, String> getProperties() {
        if (server != null) {
            return props()
        }
        server = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
        server.createContext('/') { exchange ->
            received = exchange.requestHeaders.getFirst('Cookie')
            byte[] bytes = '{"data":{"a":1}}'.getBytes('UTF-8')
            exchange.responseHeaders.add('Content-Type', 'application/json')
            if (setCookie != null) {
                exchange.responseHeaders.add('Set-Cookie', setCookie)
            }
            exchange.sendResponseHeaders(200, bytes.length)
            exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        props()
    }

    private static Map<String, String> props() {
        ['micronaut.server.port': '-1', 'micronaut.http.services.seeded.url': "http://localhost:${server.address.port}".toString()]
    }

    def cleanupSpec() {
        server?.stop(0)
    }

    private String cookieSentBy(GraphQLSession session) {
        session.executeBlocking(GraphQLRequest.builder().document('{ a }').build())
        received
    }

    def 'seeded cookies are sent on the first call and a response cookie overrides one'() {
        given:
        setCookie = null

        when:
        // tag::seed[]
        GraphQLSession session = client.newSession(['X-Tenant': 'books'],
                [GraphQLSession.Cookie.of('sid', 'seeded'), GraphQLSession.Cookie.of('scoped', '1', '/graphql')])

        then:
        cookieSentBy(session) == 'scoped=1; sid=seeded'
        // end::seed[]

        when:
        setCookie = 'sid=fresh; Path=/'
        cookieSentBy(session)
        setCookie = null

        then:
        cookieSentBy(session) == 'scoped=1; sid=fresh'
    }

    def 'sessions seeded differently do not see each other cookies'() {
        given:
        setCookie = null
        def first = client.newSession([GraphQLSession.Cookie.of('sid', 'one')])
        def second = client.newSession([GraphQLSession.Cookie.of('sid', 'two')])

        expect:
        cookieSentBy(first) == 'sid=one'
        cookieSentBy(second) == 'sid=two'
        cookieSentBy(client.newSession()) == null
        cookieSentBy(first.newSession()) == null
    }

    def 'an invalid seeded cookie is rejected'() {
        when:
        client.newSession([GraphQLSession.Cookie.of(name, value)])

        then:
        thrown(IllegalArgumentException)

        where:
        name << ['a b', 'a']
        value << ['v', 'x;y']
    }

    def 'a live session adds and removes single cookies'() {
        given:
        setCookie = null
        def session = client.newSession([GraphQLSession.Cookie.of('sid', 'one'), GraphQLSession.Cookie.of('consent', 'yes')])

        expect:
        cookieSentBy(session) == 'sid=one; consent=yes'

        when:
        // tag::mutate[]
        session.addCookie(GraphQLSession.Cookie.of('sid', 'two'))
        session.removeCookie('consent')

        then:
        cookieSentBy(session) == 'sid=two'
        // end::mutate[]

        when:
        session.addCookie(GraphQLSession.Cookie.of('scoped', '1', '/graphql'))
        session.addCookie(GraphQLSession.Cookie.of('scoped', '2', '/other'))
        session.removeCookie('scoped', '/other')
        session.removeCookie('absent')

        then:
        cookieSentBy(session) == 'scoped=1; sid=two'
        cookieSentBy(client.newSession()) == null
    }

    def 'an invalid added cookie is rejected and changes nothing'() {
        given:
        setCookie = null
        def session = client.newSession([GraphQLSession.Cookie.of('sid', 'one')])

        when:
        session.addCookie(cookie)

        then:
        thrown(IllegalArgumentException)
        cookieSentBy(session) == 'sid=one'

        where:
        cookie << [GraphQLSession.Cookie.of('a b', 'v'), GraphQLSession.Cookie.of('a', 'v', 'relative')]
    }
}
