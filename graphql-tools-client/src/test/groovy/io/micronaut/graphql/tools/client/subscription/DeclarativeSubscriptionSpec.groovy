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
package io.micronaut.graphql.tools.client.subscription

import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.PropertySource
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.declarative.BrokenClient
import io.micronaut.runtime.server.EmbeddedServer
import reactor.core.publisher.Flux
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.TimeUnit

class DeclarativeSubscriptionSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer serving = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared @AutoCleanup ApplicationContext context = serving.applicationContext.tap {
        it.environment.addPropertySource(PropertySource.of([
                'micronaut.http.services.stub.url'     : "http://localhost:${serving.port}",
                'micronaut.http.services.decl.url'     : "http://localhost:${serving.port}",
        ]))
    }

    @Shared TickClient ticks = context.getBean(TickClient)
    @Shared BrokenClient broken = context.getBean(BrokenClient)

    private static String label() {
        UUID.randomUUID().toString()
    }

    private static <T> List<T> collect(org.reactivestreams.Publisher<T> publisher) {
        Flux.from(publisher).collectList().block(Duration.ofSeconds(10))
    }

    void "a Publisher method streams the value of the root field and completes with the server"() {
        given:
        def label = label()

        when:
        def results = collect(ticks.field(3, null, label))
        def connection = StubSocket.connection(label)

        then:
        results == [1, 2, 3]
        connection.path == '/subscriptions'
        connection.received[0] == '{"type":"connection_init"}'
        connection.received[1].startsWith('{"id":"1","type":"subscribe","payload":{"query":"subscription Ticks')
        connection.received[1].contains('"operationName":"Ticks"')
        connection.received[1].contains('"variables":{"count":3')
    }

    void "a Flux method streams the data object as a bean"() {
        expect:
        collect(ticks.data(2, null, label())) == [new Tick(1), new Tick(2)]
    }

    void "the opening request carries one value for a header name"() {
        given:
        def first = label()
        def second = label()

        when:
        collect(ticks.replacingHeader(1, null, first, null))
        collect(ticks.replacingHeader(1, null, second, 'parameter'))

        then:
        StubSocket.connection(first).headers['x-fixed'] == 'method'
        StubSocket.connection(second).headers['x-fixed'] == 'parameter'
    }

    void "a stream of GraphQLResponse keeps the response of each result"() {
        when:
        def results = collect(ticks.responses(2, null, label()))

        then:
        results*.data() == [new Tick(1), new Tick(2)]
        results.every { it.errors().isEmpty() }
    }

    void "a stream of GraphQLResponse carries the errors of a result instead of failing"() {
        when:
        def results = Flux.from(ticks.responses(0, 'next-errors', label())).take(1).collectList().block(Duration.ofSeconds(10))

        then:
        results.size() == 1
        results[0].errors()*.message() == ['bad']
    }

    void "a result with errors fails a stream of data and cancels the connection"() {
        given:
        def label = label()

        when:
        Flux.from(ticks.field(0, 'next-errors', label)).blockLast(Duration.ofSeconds(10))

        then:
        def e = thrown(GraphQLErrorsException)
        e.errors*.message() == ['bad']
        StubSocket.connection(label).closed.get(5, TimeUnit.SECONDS) == 1000
    }

    void "an error message of the server fails the stream"() {
        when:
        Flux.from(ticks.field(1, 'error', label())).blockLast(Duration.ofSeconds(10))

        then:
        def e = thrown(GraphQLErrorsException)
        e.errors*.message() == ['boom']
    }

    void "the method sends nothing until it is subscribed to, and opens a connection for each subscription"() {
        given:
        def label = label()
        def stream = ticks.field(1, null, label)

        expect:
        StubSocket.connections(label).isEmpty()

        when:
        collect(stream)
        collect(stream)

        then:
        StubSocket.connections(label).size() == 2
    }

    void "cancelling the stream sends complete and closes the connection with 1000"() {
        given:
        def label = label()

        when:
        def results = Flux.from(ticks.field(2, 'hang', label)).take(1).collectList().block(Duration.ofSeconds(10))
        def connection = StubSocket.connection(label)

        then:
        results == [1]
        connection.closed.get(5, TimeUnit.SECONDS) == 1000
        connection.received.last() == '{"id":"1","type":"complete"}'
    }

    void "the header parameters and the headers of the interface go with the handshake"() {
        given:
        def label = label()

        when:
        collect(ticks.withHeader(1, null, label, 'probe-value'))
        def headers = StubSocket.connection(label).headers

        then:
        headers['x-probe'] == 'probe-value'
        headers['x-fixed'] == 'fixed'
    }

    void "a subscription method that does not return a stream of its results is rejected with the reason"() {
        when:
        call()

        then:
        def e = thrown(GraphQLClientException)
        e.code == 'unsupported-signature'
        e.message.contains(reason)

        where:
        name                | call                          | reason
        'a plain return'    | { broken.subscription() }     | 'the operation is a subscription, so the method returns a stream of its results'
        'a Mono'            | { broken.monoSubscription() } | 'reactor.core.publisher.Mono'
        'a stream of Void'  | { broken.voidSubscription() } | 'not of nothing'
    }
}
