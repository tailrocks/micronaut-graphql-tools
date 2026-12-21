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
package io.micronaut.graphql.tools.client.registry

import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.runtime.server.EmbeddedServer
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

/**
 * The base of the specs of the registry and of the named clients: an embedded GraphQL server that records what it sees, and application
 * contexts that call it through the service ids {@code shop-a} and {@code shop-b} (the second with a base path) and a service
 * {@code bad} whose URL has a path.
 */
abstract class ClientServerSpec extends Specification {

    static final String MOVE = "The URL of the service 'bad' has the path /shops/foo: move /shops/foo to micronaut.http.services.bad.path"

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
            'micronaut.server.port': -1,
            'registry.server'      : 'true',
    ])
    @Shared int port = server.port
    @Shared RegistryServer seen = server.applicationContext.getBean(RegistryServer)

    protected Map<String, Object> services() {
        [
                'micronaut.http.services.shop-a.url' : "http://localhost:$port",
                'micronaut.http.services.shop-b.url' : "http://localhost:$port",
                'micronaut.http.services.shop-b.path': '/shops/b',
                'micronaut.http.services.bad.url'    : "http://localhost:$port/shops/foo",
        ]
    }

    protected ApplicationContext start(Map<String, Object> more = [:]) {
        ApplicationContext.run(services() + more)
    }

    protected static GraphQLRequest<Map<String, Object>> query() {
        GraphQLRequest.builder().operationName('Probe').document('query Probe { a }').build()
    }

    protected String pathOf(GraphQLHttpClient client) {
        client.executeBlocking(query())
        seen.last().path()
    }

    protected static List<Throwable> causes(Throwable e) {
        List<Throwable> chain = []
        for (Throwable t = e; t != null && !chain.contains(t); t = t.cause) {
            chain << t
        }
        chain
    }
}
