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
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.http.HttpMethod
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

/**
 * The endpoint of a client is resolved against the path of its service URL, as a plain Micronaut client does, and not against the root
 * of the host.
 */
class ServicePathSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
            'micronaut.server.port'     : -1,
            'service-path.recorder'     : 'true',
    ])
    @Shared int port = server.port
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run([
            'micronaut.http.services.plain.url': "http://localhost:$port",
            'micronaut.http.services.shop.url' : "http://localhost:$port/shops/foo",
            'micronaut.http.services.slash.url': "http://localhost:$port/shops/foo/",
    ])
    @Shared PathRecorder recorder = server.applicationContext.getBean(PathRecorder)
    @Shared InjectedClients clients = context.getBean(InjectedClients)

    private String pathOf(GraphQLHttpClient client, HttpMethod method = HttpMethod.POST) {
        client.executeBlocking(GraphQLRequest.builder().document('{ a }').httpMethod(method).build())
        recorder.lastPath()
    }

    void "an injected client requests the endpoint under the path of the service URL"() {
        expect:
        pathOf(client) == path

        where:
        client                         || path
        clients.plainDefault           || '/graphql'
        clients.plainEndpoint          || '/admin/api/graphql.json'
        clients.shopDefault            || '/shops/foo/graphql'
        clients.shopEndpoint           || '/shops/foo/admin/api/graphql.json'
        clients.shopRelativeEndpoint   || '/shops/foo/admin/api/graphql.json'
        clients.slashDefault           || '/shops/foo/graphql'
        clients.slashEndpoint          || '/shops/foo/admin/api/graphql.json'
        clients.slashRelativeEndpoint  || '/shops/foo/admin/api/graphql.json'
    }

    void "a GET request keeps the path of the service URL too"() {
        expect:
        pathOf(clients.shopEndpoint, HttpMethod.GET) == '/shops/foo/admin/api/graphql.json'
    }

    void "a declarative client requests the endpoint under the path of the service URL"() {
        given:
        def client = context.getBean(type)

        when:
        client.data()

        then:
        recorder.lastPath() == path

        where:
        type                                || path
        ShopClients.PlainDefault            || '/graphql'
        ShopClients.PlainEndpoint           || '/admin/api/graphql.json'
        ShopClients.ShopDefault             || '/shops/foo/graphql'
        ShopClients.ShopEndpoint            || '/shops/foo/admin/api/graphql.json'
        ShopClients.ShopRelativeEndpoint    || '/shops/foo/admin/api/graphql.json'
        ShopClients.SlashEndpoint           || '/shops/foo/admin/api/graphql.json'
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
        endpoint << ['/graphql', '/shops/foo/admin/api/graphql.json', '/shops/foo/']
    }
}
