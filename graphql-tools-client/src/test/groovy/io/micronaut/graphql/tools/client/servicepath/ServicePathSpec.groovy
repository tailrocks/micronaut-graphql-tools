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
package io.micronaut.graphql.tools.client.servicepath

import io.micronaut.context.ApplicationContext
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.http.HttpMethod
import io.micronaut.http.HttpRequest
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

/**
 * A client resolves its endpoint under the base path of its service, {@code micronaut.http.services.<id>.path}, as a plain Micronaut
 * client does, whether or not the annotation sets an endpoint. A path in the service URL is a configuration error.
 */
class ServicePathSpec extends Specification {

    private static final String ENDPOINT = '/admin/api/2026-07/graphql.json'

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
            'micronaut.server.port'     : -1,
            'service-path.recorder'     : 'true',
    ])
    @Shared int port = server.port
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run([
            'micronaut.http.services.plain.url' : "http://localhost:$port",
            'micronaut.http.services.shop.url'  : "http://localhost:$port",
            'micronaut.http.services.shop.path' : '/shops/acme',
            'micronaut.http.services.slash.url' : "http://localhost:$port",
            'micronaut.http.services.slash.path': '/shops/acme/',
            'micronaut.http.services.bad.url'   : "http://localhost:$port/shops/foo",
            'micronaut.http.services.encoded.url': "http://localhost:$port/shops%20x",
            'service-path.literal'              : "http://localhost:$port/shops/foo",
    ])
    @Shared PathRecorder recorder = server.applicationContext.getBean(PathRecorder)
    @Shared InjectedClients clients = context.getBean(InjectedClients)

    private String pathOf(GraphQLHttpClient client, HttpMethod method = HttpMethod.POST) {
        client.executeBlocking(GraphQLRequest.builder().document('{ a }').httpMethod(method).build())
        recorder.lastPath()
    }

    void "an injected client requests the endpoint under the path of the service"() {
        expect:
        pathOf(client) == path

        where:
        client                         || path
        clients.plainDefault           || '/graphql'
        clients.plainEndpoint          || ENDPOINT
        clients.shopDefault            || '/shops/acme/graphql'
        clients.shopEndpoint           || '/shops/acme' + ENDPOINT
        clients.shopRelativeEndpoint   || '/shops/acme' + ENDPOINT
        clients.slashDefault           || '/shops/acme/graphql'
        clients.slashEndpoint          || '/shops/acme' + ENDPOINT
        clients.slashRelativeEndpoint  || '/shops/acme' + ENDPOINT
    }

    void "a GET request goes under the path of the service too"() {
        expect:
        pathOf(clients.shopEndpoint, HttpMethod.GET) == '/shops/acme' + ENDPOINT
    }

    void "a declarative client requests the endpoint under the path of the service"() {
        given:
        def client = context.getBean(type)

        when:
        client.data()

        then:
        recorder.lastPath() == path

        where:
        type                                || path
        ShopClients.PlainDefault            || '/graphql'
        ShopClients.PlainEndpoint           || ENDPOINT
        ShopClients.ShopDefault             || '/shops/acme/graphql'
        ShopClients.ShopEndpoint            || '/shops/acme' + ENDPOINT
        ShopClients.ShopRelativeEndpoint    || '/shops/acme' + ENDPOINT
        ShopClients.SlashEndpoint           || '/shops/acme' + ENDPOINT
    }

    void "a GraphQL client and a plain client of one service request the same path"() {
        given:
        def plain = context.getBean(PlainClients)

        when:
        plain.shop.toBlocking().exchange(HttpRequest.POST(ENDPOINT, '{}'))
        def plainPath = recorder.lastPath()

        then:
        plainPath == '/shops/acme' + ENDPOINT
        pathOf(clients.shopEndpoint) == plainPath
    }

    void "a client of a URL with a path requests the path of the URL, as a plain client does"() {
        given:
        def plain = context.getBean(PlainClients)

        when:
        plain.literal.toBlocking().exchange(HttpRequest.POST('/graphql', '{}'))
        def plainPath = recorder.lastPath()

        then:
        plainPath == '/shops/foo/graphql'
        pathOf(clients.literalDefault) == plainPath
        context.getBean(ShopClients.LiteralDefault).data() == 1
        recorder.lastPath() == plainPath
    }

    void "a service whose URL has a path is a configuration error for a GraphQL client, and not for a plain client"() {
        when:
        context.getBean(BadClients).http

        then:
        def e = thrown(Exception)
        causes(e).any { it instanceof ConfigurationException && it.message == MOVE }

        when:
        context.getBean(BadClients).webSocket

        then:
        def ws = thrown(Exception)
        causes(ws).any { it instanceof ConfigurationException && it.message == MOVE }

        when:
        context.getBean(ShopClients.BadEndpoint)

        then:
        def declarative = thrown(Exception)
        causes(declarative).any { it instanceof ConfigurationException && it.message == MOVE }

        expect:
        context.getBean(PlainClients).bad.toBlocking().exchange(HttpRequest.POST('/graphql', '{}')).status().code == 200
    }

    void "a declarative client of a service whose URL has an encoded path fails at its creation, with the decoded path"() {
        when:
        context.getBean(ShopClients.EncodedEndpoint)

        then:
        def e = thrown(Exception)
        causes(e).any { it instanceof ConfigurationException && it.message == ENCODED }
    }

    void "a session matches its cookies against the path of the service and the endpoint"() {
        given:
        def session = clients.shopEndpoint.newSession([GraphQLSession.Cookie.of('k', 'v', '/shops/acme')])

        when:
        session.executeBlocking(GraphQLRequest.builder().document('{ a }').build())

        then:
        recorder.lastCookie() == 'k=v'
    }

    void "a session of a client of a URL with a path matches its cookies against the path of that URL"() {
        given:
        def session = clients.literalDefault.newSession([
                GraphQLSession.Cookie.of('k', 'v', '/shops/foo'),
                GraphQLSession.Cookie.of('other', 'v', '/other'),
        ])

        when:
        session.executeBlocking(GraphQLRequest.builder().document('{ a }').build())

        then:
        recorder.lastPath() == '/shops/foo/graphql'
        recorder.lastCookie() == 'k=v'
    }

    void "a builder client requests the endpoint it was given, whatever the path of that URL"() {
        given:
        def client = GraphQLHttpClient.builder()
                .endpoint(URI.create("http://localhost:$port$endpoint"))
                .objectMapper(context.getBean(io.micronaut.serde.ObjectMapper))
                .build()

        expect:
        pathOf(client) == endpoint

        cleanup:
        client?.close()

        where:
        endpoint << ['/graphql', '/shops/acme' + ENDPOINT, '/shops/acme/']
    }

    private static final String MOVE = "The URL of the service 'bad' has the path /shops/foo: move /shops/foo to micronaut.http.services.bad.path"

    private static final String ENCODED = "The URL of the service 'encoded' has the path /shops x: move /shops x to micronaut.http.services.encoded.path"

    private static List<Throwable> causes(Throwable failure) {
        List<Throwable> all = []
        for (Throwable t = failure; t != null && !all.contains(t); t = t.cause) {
            all << t
        }
        all
    }
}
