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
import io.micronaut.serde.ObjectMapper
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A header and a cookie that one call sets reach the explicit endpoint on that call only, and never change the session or another session.
 */
class RequestScopedClientTest extends Specification {

    def 'a request-scoped header and cookie apply to one call of an explicit endpoint only'() {
        given:
        List<List<String>> seen = new CopyOnWriteArrayList<>()
        HttpServer server = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
        server.createContext('/explicit/graphql') { exchange ->
            exchange.requestBody.readAllBytes()
            seen.add([exchange.requestURI.path, exchange.requestHeaders.getFirst('X-Session'),
                      exchange.requestHeaders.getFirst('X-Request'), exchange.requestHeaders.getFirst('Cookie')])
            byte[] body = '{"data":{"ok":true}}'.getBytes(StandardCharsets.UTF_8)
            exchange.responseHeaders.add('Content-Type', 'application/json')
            exchange.sendResponseHeaders(200, body.length)
            exchange.responseBody.write(body)
            exchange.close()
        }
        server.start()
        ObjectMapper.CloseableObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
        GraphQLHttpClient.Managed client = GraphQLHttpClient.builder()
                .endpoint(URI.create("http://localhost:${server.address.port}/explicit/graphql"))
                .objectMapper(mapper)
                .build()

        when:
        GraphQLSession alpha = client.newSession(['X-Session': 'alpha'], [GraphQLSession.Cookie.of('sid', 'alpha')])
        GraphQLSession beta = client.newSession(['X-Session': 'beta'], [GraphQLSession.Cookie.of('sid', 'beta')])
        GraphQLRequest request = GraphQLRequest.builder().document('{ ok }').build()
        alpha.executeBlocking(request) { http ->
            http.headers.set('X-Request', 'once')
            http.headers.set('X-Session', 'override')
            http.headers.set('Cookie', 'sid=override')
        }
        alpha.executeBlocking(request)
        beta.executeBlocking(request)

        then:
        seen[0] == ['/explicit/graphql', 'override', 'once', 'sid=override']
        seen[1] == ['/explicit/graphql', 'alpha', null, 'sid=alpha']
        seen[2] == ['/explicit/graphql', 'beta', null, 'sid=beta']
        alpha.cookies[0].value() == 'alpha'

        cleanup:
        client?.close()
        mapper?.close()
        server?.stop(0)
    }
}
