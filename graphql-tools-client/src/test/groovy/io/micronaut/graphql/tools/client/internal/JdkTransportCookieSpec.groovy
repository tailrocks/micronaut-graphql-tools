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
package io.micronaut.graphql.tools.client.internal

import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.PropertySource
import io.micronaut.core.annotation.AnnotationMetadata
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.call.Clients
import io.micronaut.graphql.tools.client.call.StubController
import io.micronaut.http.client.HttpClientRegistry
import io.micronaut.http.client.jdk.DefaultJdkHttpClient
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.function.Consumer

/**
 * On the JDK HTTP transport, the library's cookie jar is the only cookie store. The JDK client of Micronaut core 4.10.16
 * installed a cookie manager of its own, which kept the cookies of earlier responses and replayed them next to the jar's header; core 5
 * installs none, so these tests pin the behaviour on the 5.x line.
 */
class JdkTransportCookieSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer serving = ApplicationContext.run(EmbeddedServer, [
            'test.jdk-transport'       : true,
            'micronaut.server.port'    : -1,
    ])
    @Shared @AutoCleanup ApplicationContext context = serving.applicationContext.tap {
        it.environment.addPropertySource(PropertySource.of(['micronaut.http.services.stub.url': "http://localhost:${serving.port}"]))
    }

    @Shared Clients clients = context.getBean(Clients)
    @Shared StubController server = context.getBean(StubController)

    private static Consumer setCookies(String... cookies) {
        { req -> cookies.each { req.header('X-Set-Cookie', it) } } as Consumer
    }

    private static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().document('{ a }').build()
    }

    private String cookieSent(GraphQLHttpClient client) {
        client.executeBlocking(query())
        server.last().headers().get('cookie')?.join('|')
    }

    private String cookieSent(GraphQLSession session) {
        session.executeBlocking(query())
        server.last().headers().get('cookie')?.join('|')
    }

    void "the injected clients run on the JDK transport"() {
        expect:
        context.getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA) instanceof DefaultJdkHttpClient
    }

    void "a session sends the cookie that a response set exactly once"() {
        given:
        def session = clients.stub.newSession()
        session.executeBlocking(query(), setCookies('sid=a; Path=/'))

        expect:
        cookieSent(session) == 'sid=a'
        cookieSent(session) == 'sid=a'
    }

    void "a stateless client sends no cookie after the server set one"() {
        given:
        clients.stub.executeBlocking(query(), setCookies('sid=a; Path=/'))

        expect:
        cookieSent(clients.stub) == null
        cookieSent(clients.stub) == null
    }

    void "a stateless client sends no cookie that a session of the same client received"() {
        given:
        clients.stub.newSession().executeBlocking(query(), setCookies('sid=a; Path=/'))

        expect:
        cookieSent(clients.stub) == null
    }

    void "a client of the builder on a JDK transport keeps no cookies either"() {
        given:
        def transport = context.getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA)
        def built = GraphQLHttpClient.builder()
                .endpoint(URI.create("http://localhost:${serving.port}/graphql"))
                .objectMapper(context.getBean(ObjectMapper))
                .httpClient(transport)
                .build()
        def session = built.newSession()
        session.executeBlocking(query(), setCookies('sid=a; Path=/'))

        expect:
        cookieSent(session) == 'sid=a'
        cookieSent(built) == null

        cleanup:
        built?.close()
    }
}
