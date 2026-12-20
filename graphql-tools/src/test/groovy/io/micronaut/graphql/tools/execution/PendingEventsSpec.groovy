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
package io.micronaut.graphql.tools.execution

import graphql.GraphQLContext
import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.ApplicationContext
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.convert.value.ConvertibleValues
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.WsConfiguration.OverflowPolicy
import io.micronaut.graphql.tools.internal.execution.ExecutionState
import io.micronaut.graphql.tools.internal.execution.StreamDataFetcher
import io.micronaut.graphql.tools.internal.execution.StreamDataFetcher.PendingEvents
import io.micronaut.graphql.tools.internal.execution.SubscriptionFailure
import org.reactivestreams.Publisher
import reactor.core.publisher.BaseSubscriber
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import spock.lang.Specification

import java.util.concurrent.atomic.AtomicBoolean

/**
 * {@code max-pending-events} and {@code overflow-policy}: the events that a source pushes while the client has not asked for
 * them are held up to the bound, and past it the subscription ends with an error or the new event is dropped. The source is a
 * unicast sink, which keeps what it cannot deliver without a limit of its own, as a hot source of an application can.
 */
class PendingEventsSpec extends Specification {

    Sinks.Many<Integer> source = Sinks.many().unicast().onBackpressureBuffer()
    AtomicBoolean sourceCancelled = new AtomicBoolean()

    def "with the policy error, the event past the bound ends the subscription with an overflow error and cancels the source"() {
        given:
        def client = subscribe(new PendingEvents(2, OverflowPolicy.ERROR), GraphQLTransport.WEBSOCKET)

        when: 'the source pushes three events while the client has asked for none'
        (1..3).each { source.tryEmitNext(it) }

        then: 'the source is cancelled at once, and what is held is not grown'
        sourceCancelled.get()
        client.received.isEmpty()

        when: 'the client reads'
        client.request(10)

        then: 'it gets the two events that were held, and then the error'
        client.received == [1, 2]
        client.failure instanceof SubscriptionFailure
        (client.failure as SubscriptionFailure).errors()*.extensions == [[code: 'SUBSCRIPTION_OVERFLOW']]
        (client.failure as SubscriptionFailure).errors()[0].message.contains('more than 2 were waiting')
    }

    def "events that the client keeps up with never reach the bound"() {
        given:
        def client = subscribe(new PendingEvents(2, OverflowPolicy.ERROR), GraphQLTransport.WEBSOCKET)
        client.request(1000)

        when:
        (1..500).each { source.tryEmitNext(it) }

        then:
        client.received == (1..500).toList()
        client.failure == null
        !sourceCancelled.get()
    }

    def "with the policy drop-latest, the events past the bound are dropped and the subscription goes on"() {
        given:
        def client = subscribe(new PendingEvents(2, OverflowPolicy.DROP_LATEST), GraphQLTransport.WEBSOCKET)

        when: 'five events arrive with no demand, then the client reads'
        (1..5).each { source.tryEmitNext(it) }
        client.request(10)

        then: 'it gets the two that were held'
        client.received == [1, 2]
        client.failure == null
        !client.completed
        !sourceCancelled.get()

        when: 'the subscription is still alive for the next events'
        source.tryEmitNext(6)
        source.tryEmitComplete()

        then:
        client.received == [1, 2, 6]
        client.completed
    }

    def "a stream without a bound passes every event on, as it always did"() {
        given:
        def client = subscribe(null, GraphQLTransport.WEBSOCKET)

        when:
        (1..5).each { source.tryEmitNext(it) }
        client.request(10)

        then:
        client.received == [1, 2, 3, 4, 5]
    }

    def "the bound applies to a WebSocket operation only"() {
        given:
        def client = subscribe(new PendingEvents(2, OverflowPolicy.ERROR), GraphQLTransport.HTTP)

        when:
        (1..5).each { source.tryEmitNext(it) }
        client.request(10)

        then:
        client.received == [1, 2, 3, 4, 5]
        client.failure == null
    }

    def "an error of the source that is not the bound is not reported as an overflow"() {
        given:
        def client = subscribe(new PendingEvents(2, OverflowPolicy.ERROR), GraphQLTransport.WEBSOCKET)
        def failure = reactor.core.Exceptions.failWithOverflow('the source is overrun by its own producer')

        when:
        source.tryEmitError(failure)
        client.request(1)

        then:
        client.failure.is(failure)
    }

    def "the options are read from the configuration, with the spellings of the other keys, and default to no bound"() {
        given:
        def context = ApplicationContext.run(properties + ['micronaut.graphql.tools.eager-init': false], 'test')

        expect:
        def ws = context.getBean(GraphQLToolsConfiguration).graphqlWs
        PendingEvents.of(ws) == expected

        cleanup:
        context.close()

        where:
        properties                                                                                                               | expected
        [:]                                                                                                                      | null
        ['micronaut.graphql.tools.graphql-ws.max-pending-events': 5]                                                              | new PendingEvents(5, OverflowPolicy.ERROR)
        ['micronaut.graphql.tools.graphql-ws.max-pending-events': 5, 'micronaut.graphql.tools.graphql-ws.overflow-policy': 'drop-latest'] | new PendingEvents(5, OverflowPolicy.DROP_LATEST)
    }

    def "a negative bound fails the configuration"() {
        when:
        new GraphQLToolsConfiguration.WsConfiguration().maxPendingEvents = -1

        then:
        thrown(IllegalArgumentException)
    }

    private Client subscribe(PendingEvents pending, GraphQLTransport transport) {
        def state = new ExecutionState(PropagatedContext.empty(), transport, null, null, ConvertibleValues.empty(), null, null)
        def context = GraphQLContext.newContext().build()
        state.storeIn(context)
        def environment = Stub(DataFetchingEnvironment) { getGraphQlContext() >> context }
        DataFetcher<Object> method = { env -> source.asFlux().doOnCancel { sourceCancelled.set(true) } }
        def events = new StreamDataFetcher(method, ConversionService.SHARED, null, pending).get(environment) as Publisher
        def client = new Client()
        Flux.from(events).subscribe(client)
        client
    }

    /** A subscriber that asks for nothing until the test says so. */
    private static class Client extends BaseSubscriber<Integer> {
        final List<Integer> received = []
        Throwable failure
        boolean completed

        @Override
        protected void hookOnSubscribe(org.reactivestreams.Subscription subscription) {
        }

        @Override
        protected void hookOnNext(Integer value) {
            received << value
        }

        @Override
        protected void hookOnError(Throwable throwable) {
            failure = throwable
        }

        @Override
        protected void hookOnComplete() {
            completed = true
        }
    }
}
