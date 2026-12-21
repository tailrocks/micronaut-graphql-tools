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
import io.micronaut.discovery.exceptions.NoAvailableServiceException
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.inject.qualifiers.Qualifiers
import spock.lang.AutoCleanup
import spock.lang.Shared

import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/**
 * A service id that has no {@code micronaut.http.services} entry is not checked when a client is created, for the registry and for a
 * configured client as for {@code @GraphQLClient}: the client exists, and the first call fails with a {@code GraphQLTransportException}
 * whose cause is the {@code NoAvailableServiceException} of Micronaut.
 */
class UnknownServiceSpec extends ClientServerSpec {

    @Shared @AutoCleanup ApplicationContext context = start(['micronaut.graphql.tools.client.clients.ghost.service-id': 'nowhere'])

    private GraphQLHttpClient registered() {
        context.getBean(GraphQLHttpClients).forService('nowhere')
    }

    private GraphQLHttpClient named() {
        context.getBean(GraphQLHttpClient, Qualifiers.byName('ghost'))
    }

    private GraphQLHttpClient annotated() {
        context.getBean(Injections.Unknown).client
    }

    void "a client of an unknown service id is created, and its first call fails the same way for each way to get one"() {
        given:
        def client = this."$way"()

        expect:
        client != null

        when:
        client.executeBlocking(query())

        then:
        def e = thrown(GraphQLTransportException)
        causes(e).any { it instanceof NoAvailableServiceException }

        where:
        way << ['registered', 'named', 'annotated']
    }

    void "the registry caches the client of an unknown service id like any other, and its asynchronous call fails the future"() {
        given:
        def clients = context.getBean(GraphQLHttpClients)

        expect:
        clients.forService('nowhere').is(clients.forService('nowhere'))

        when:
        clients.forService('nowhere').executeAsync(query()).get(5, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        causes(e).any { it instanceof NoAvailableServiceException }
    }
}
