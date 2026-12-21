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

import io.micronaut.context.BeanProvider
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.registry.GraphQLHttpClients
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import jakarta.inject.Named
import spock.lang.Specification

@MicronautTest
class NamedClientsTest extends Specification implements TestPropertyProvider {

    private static final GraphQLRequest<Map<String, Object>> SEARCH =
            GraphQLRequest.builder().document('{ searchProfile(contains: "bob") { username } }').build()

    private static final Map<String, Object> BOB = [searchProfile: [[username: 'bob']]]

    // tag::named-injection[]
    @Inject
    @Named('shop-a')
    GraphQLHttpClient shopA

    @Inject
    @Named('shop-b')
    GraphQLHttpClient shopB

    @Inject
    @Named('shop-a')
    BeanProvider<GraphQLHttpClient> lazyShopA
    // end::named-injection[]

    // tag::registry-injection[]
    @Inject
    GraphQLHttpClients clients
    // end::registry-injection[]

    // tag::named-configuration[]
    @Override
    Map<String, String> getProperties() {
        [
                'micronaut.server.port'                                                : '-1',
                'micronaut.graphql.tools.client.clients.shop-a.service-id'             : 'example',
                'micronaut.graphql.tools.client.clients.shop-a.endpoint'               : '/graphql',
                'micronaut.graphql.tools.client.clients.shop-b.service-id'             : 'example',
                'micronaut.graphql.tools.client.clients.shop-b.endpoint'               : '/graphql',
                'micronaut.graphql.tools.client.clients.shop-b.fail-on-error-status'   : 'true',
        ]
    }
    // end::named-configuration[]

    def 'a named client calls its server'() {
        expect:
        // tag::named-call[]
        def response = shopA.executeBlocking(SEARCH)

        response.dataOrThrow() == BOB
        // end::named-call[]
    }

    def 'a provider resolves the named client when it is asked'() {
        expect:
        // tag::named-provider[]
        def client = lazyShopA.get()

        client.is(shopA)
        // end::named-provider[]
    }

    def 'a client that fails on an error status is another client'() {
        expect:
        // tag::named-status[]
        !shopA.is(shopB)
        // end::named-status[]
        shopB.executeBlocking(SEARCH).dataOrThrow() == BOB
    }

    def 'the registry returns the client of a key'() {
        expect:
        // tag::registry-call[]
        def client = clients.forService('example')

        client.is(clients.forService('example'))
        client.is(shopA)
        client.executeBlocking(SEARCH).dataOrThrow() == BOB
        // end::registry-call[]
    }

    def 'a client of a target that is known at run time is created on the first call'() {
        expect:
        // tag::registry-endpoint[]
        def tenant = 'example' // from a request, a database or the configuration

        def client = clients.forService(tenant, '/graphql')

        client.executeBlocking(SEARCH).dataOrThrow() == BOB
        // end::registry-endpoint[]
    }

}
