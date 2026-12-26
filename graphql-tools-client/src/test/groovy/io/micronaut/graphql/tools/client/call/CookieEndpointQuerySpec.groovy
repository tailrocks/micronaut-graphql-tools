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
package io.micronaut.graphql.tools.client.call

import com.sun.net.httpserver.HttpServer
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession.Cookie
import io.micronaut.http.HttpMethod
import io.micronaut.http.MutableHttpRequest
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer

/**
 * The cookies of a session are matched against the path of the endpoint. The query string of an endpoint is part of the address that
 * is called, not of that path.
 */
class CookieEndpointQuerySpec extends Specification {

    @Shared List<Map<String, String>> requests = new CopyOnWriteArrayList<>()
    @Shared HttpServer server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    @Shared @AutoCleanup ApplicationContext context
    @Shared QueriedClients clients

    def setupSpec() {
        server.createContext('/') { exchange ->
            requests << [query: exchange.requestURI.rawQuery, cookie: exchange.requestHeaders.getFirst('Cookie')]
            exchange.requestHeaders.get('X-Set-Cookie')?.each { exchange.responseHeaders.add('Set-Cookie', it) }
            byte[] body = '{"data":{"a":1}}'.bytes
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, body.length)
            exchange.responseBody.write(body)
            exchange.close()
        }
        server.start()
        context = ApplicationContext.run(['micronaut.http.services.queried.url': "http://127.0.0.1:${server.address.port}".toString()])
        clients = context.getBean(QueriedClients)
    }

    def cleanupSpec() {
        server.stop(0)
    }

    private static GraphQLRequest<Map<String, Object>> query(HttpMethod method = HttpMethod.POST) {
        GraphQLRequest.builder().document('{ a }').httpMethod(method).build()
    }

    private static Consumer<MutableHttpRequest<?>> setCookie(String cookie) {
        { MutableHttpRequest<?> http -> http.header('X-Set-Cookie', cookie) } as Consumer<MutableHttpRequest<?>>
    }

    void "a cookie of the path of the endpoint is sent with a #method request to an endpoint that has a query string"() {
        given:
        def session = clients.plain.newSession()

        when:
        session.executeBlocking(query(method), setCookie('sid=abc; Path=/graphql'))
        session.executeBlocking(query(method))

        then:
        requests.last().cookie == 'sid=abc'
        requests.last().query.startsWith('tenant=a')

        where:
        method << [HttpMethod.POST, HttpMethod.GET]
    }

    void "a cookie without a path takes the directory of the path of the #client endpoint"() {
        given:
        def session = clients."$client".newSession()

        when:
        session.executeBlocking(query(), setCookie('sid=abc'))

        then:
        session.cookies*.path() == [directory]

        when:
        session.addCookie(Cookie.of('exact', '1', path))
        session.executeBlocking(query())

        then:
        requests.last().cookie == 'exact=1; sid=abc'
        requests.last().query == sent

        where:
        client       | path           | directory | sent
        'plain'      | '/graphql'     | '/'       | 'tenant=a'
        'slashed'    | '/api/graphql' | '/api'    | 'next=/x/y'
        'fragmented' | '/api/graphql' | '/api'    | null
    }
}
