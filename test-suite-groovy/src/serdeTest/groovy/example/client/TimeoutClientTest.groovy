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

import example.client.ServiceClient.Viewer
import io.micronaut.graphql.tools.client.GraphQLClientAttributes
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import io.micronaut.test.support.TestPropertyProvider
import jakarta.inject.Inject
import spock.lang.Specification

import java.time.Duration

@MicronautTest
class TimeoutClientTest extends Specification implements TestPropertyProvider {

    @Inject
    TimeoutClient client

    @Inject
    @GraphQLClient(value = '/', endpoint = '/slow/graphql')
    GraphQLHttpClient lowLevel

    @Inject
    SlowServer server

    @Override
    Map<String, String> getProperties() {
        ['micronaut.server.port': '-1', 'example.client.viewer-timeout': '300ms']
    }

    def cleanup() {
        server.delay(Duration.ZERO)
    }

    def 'a slow call fails at its deadline'() {
        given:
        server.delay(Duration.ofSeconds(2))

        when:
        // tag::declarative[]
        client.quick()

        then:
        GraphQLTransportException failure = thrown()
        failure.timeout
        failure.code == 'transport-timeout'
        // end::declarative[]

        when: 'the deadline comes from a property'
        client.configurable()

        then:
        GraphQLTransportException configured = thrown()
        configured.timeout

        and: 'an operation without a deadline waits for the transport'
        client.unbounded() == new Viewer('bob')
    }

    def 'a fast call is not affected'() {
        expect:
        client.unbounded() == new Viewer('bob')
        client.quick() == new Viewer('bob')
    }

    def 'a request carries its deadline'() {
        given:
        server.delay(Duration.ofSeconds(2))

        when:
        // tag::request[]
        def request = GraphQLRequest.builder()
                .document('{ currentUser { username } }')
                .timeout(Duration.ofMillis(300))
                .build()

        lowLevel.executeBlocking(request)

        then:
        GraphQLTransportException failure = thrown()
        failure.timeout
        // end::request[]
    }

    def 'an attribute bounds a call that has no request'() {
        given:
        server.delay(Duration.ofSeconds(2))
        def request = GraphQLRequest.builder().document('{ currentUser { username } }').build()

        when:
        // tag::attribute[]
        lowLevel.executeBlocking(request) { http -> http.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofMillis(300)) }

        then:
        GraphQLTransportException failure = thrown()
        failure.timeout
        // end::attribute[]

        and:
        !lowLevel.executeBlocking(request).hasErrors()
    }

}
