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
package io.micronaut.graphql.tools.client.builder

import io.micronaut.context.ApplicationContext
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

/**
 * An observer bean of the public type feeds the clients that an application context creates: an injected low-level client and a
 * declarative one, each with the response that it saw.
 */
class InjectedClientObserverSpec extends Specification {

    @Shared @AutoCleanup ScriptedGraphQLServer server = new ScriptedGraphQLServer()
    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run([
            'builder-parity.observer'                : 'true',
            'micronaut.http.services.scripted.url'   : server.base(),
    ])
    @Shared RecordingClientObserver observer = context.getBean(RecordingClientObserver)
    @Shared ObservedClients clients = context.getBean(ObservedClients)

    def setup() {
        observer.events().clear()
    }

    void "an observer bean sees the calls of an injected client"() {
        when:
        def response = clients.injected.executeBlocking(io.micronaut.graphql.tools.client.GraphQLRequest.builder()
                .document('query Lookup { a }').operationName('Lookup').build())

        then:
        response.data == [a: 1]
        observer.events() == ['start Lookup QUERY', 'response 200 token-200 null', 'end Lookup SUCCESS']
    }

    void "an observer bean sees the calls of a declarative client"() {
        when:
        def value = clients.declarative.lookup()

        then:
        value == 1
        observer.events() == ['start Lookup QUERY', 'response 200 token-200 null', 'end Lookup SUCCESS']
    }

    void "an observer bean sees the calls of a session of an injected client"() {
        when:
        clients.injected.newSession().executeBlocking(io.micronaut.graphql.tools.client.GraphQLRequest.builder()
                .document('query Lookup { a }').operationName('Lookup').build())

        then:
        observer.events() == ['start Lookup QUERY', 'response 200 token-200 null', 'end Lookup SUCCESS']
    }
}
