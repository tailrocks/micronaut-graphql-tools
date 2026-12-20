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
package io.micronaut.graphql.tools.ws

import graphql.ExecutionResult
import graphql.ExecutionResultImpl
import graphql.GraphQLContext
import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration
import io.micronaut.context.BeanContext
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.convert.value.ConvertibleValues
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.WsConfiguration.OverflowPolicy
import io.micronaut.graphql.tools.execution.GraphQLTransport
import io.micronaut.graphql.tools.internal.execution.ExecutionState
import io.micronaut.graphql.tools.internal.execution.StreamDataFetcher
import io.micronaut.graphql.tools.internal.execution.StreamDataFetcher.PendingEvents
import io.micronaut.graphql.tools.internal.ws.ApolloWsConfiguration
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.json.JsonMapper
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.scheduling.executor.ExecutorSelector
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import spock.lang.Specification

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * {@code max-pending-events} with the policy {@code error}: the events that were held when the bound was reached are written
 * first, in order, and then the error ends the operation. {@code PendingEventsSpec} checks the bound alone; this checks it
 * through the handlers of both protocols, with a client that reads slowly: every write stays pending until the spec releases it, so
 * events queue up in the pipeline of the handler, and an error that reached that pipeline at once would discard them and cancel
 * the write in progress.
 */
class OverflowDeliverySpec extends Specification {

    /** The most events of one source that the spec emits: the bound is reached long before. */
    private static final int LIMIT = 10_000

    Sinks.Many<ExecutionResult> source = Sinks.many().unicast().onBackpressureBuffer()
    AtomicBoolean sourceCancelled = new AtomicBoolean()

    /** The messages that the handler handed to the session, in order. */
    List<Map> written = new CopyOnWriteArrayList<>()

    /** The writes that the session has not completed, oldest first. */
    List<Sinks.Empty<Void>> pending = new CopyOnWriteArrayList<>()

    /** The writes that the session cancelled. */
    List<Map> cancelled = new CopyOnWriteArrayList<>()

    volatile boolean slowWriter

    def "#protocol: the events held at the bound are written in order, and then the overflow error"() {
        given:
        def client = connect(protocol, new PendingEvents(2, OverflowPolicy.ERROR))
        client.subscribe()

        when: 'the source pushes events until the bound cancels it, while the client reads nothing'
        def emitted = emitUntilCancelled()

        and: 'the client reads everything'
        releaseWrites()

        then: 'the last event is the one that found the bound reached, and was dropped'
        emitted.size() > 3
        sourceCancelled.get()

        and: 'every event before it was written, in order, and then the error ended the operation'
        written*.type == [data] * (emitted.size() - 1) + ['error']
        written.findAll { it.type == data }.collect { it.payload.data.n } == (1..<emitted.size()).toList()
        cancelled.isEmpty()
        errorOf(written.last())*.message == expectedMessages
        errorOf(written.last())*.extensions*.code == expectedCodes

        where:
        protocol | data   | expectedMessages                                                                                         | expectedCodes
        'ws'     | 'next' | ['The subscription was ended because the client did not read its events: more than 2 were waiting.'] | ['SUBSCRIPTION_OVERFLOW']
        'apollo' | 'data' | []                                                                                                       | []
    }

    def "#protocol: an error of the source that is not the bound is written after the events that came before it"() {
        given:
        def client = connect(protocol, new PendingEvents(1000, OverflowPolicy.ERROR))
        client.subscribe()

        when:
        (1..5).each { emit(it) }
        source.tryEmitError(new IllegalStateException('the source failed'))
        releaseWrites()

        then:
        written*.type == [data] * 5 + ['error']
        written.findAll { it.type == data }.collect { it.payload.data.n } == [1, 2, 3, 4, 5]
        cancelled.isEmpty()

        where:
        protocol | data
        'ws'     | 'next'
        'apollo' | 'data'
    }

    def "#protocol: a client that completes the operation stops it at once, with a write in progress"() {
        given:
        def client = connect(protocol, new PendingEvents(2, OverflowPolicy.ERROR))
        client.subscribe()
        (1..5).each { emit(it) }
        assert pending.size() == 1

        when:
        client.stop()
        releaseWrites()

        then: 'the source and the write in progress are cancelled, and no event is written after it'
        sourceCancelled.get()
        cancelled*.type == [data]
        written*.type.count(data) == 1
        !written*.type.contains('error')

        where:
        protocol | data
        'ws'     | 'next'
        'apollo' | 'data'
    }

    private List<Integer> emitUntilCancelled() {
        List<Integer> emitted = []
        int n = 0
        while (!sourceCancelled.get() && n < LIMIT) {
            emitted << ++n
            emit(n)
        }
        emitted
    }

    private void emit(int n) {
        source.tryEmitNext(ExecutionResultImpl.newExecutionResult().data([n: n]).build())
    }

    /** Completes the writes in the order they were started, until none is left: each completion may start the next one. */
    private void releaseWrites() {
        while (!pending.isEmpty()) {
            pending.remove(0).tryEmitEmpty()
        }
    }

    /** The errors of an {@code error} message; the Apollo protocol's has no payload. */
    private static List<Map> errorOf(Map message) {
        message.payload ?: []
    }

    private Rig connect(String protocol, PendingEvents bound) {
        def state = new ExecutionState(PropagatedContext.empty(), GraphQLTransport.WEBSOCKET, null, null, ConvertibleValues.empty(), null, null)
        def context = GraphQLContext.newContext().build()
        state.storeIn(context)
        def environment = Stub(DataFetchingEnvironment) { getGraphQlContext() >> context }
        DataFetcher<Object> method = { env -> source.asFlux().doOnCancel { sourceCancelled.set(true) } }
        Publisher events = new StreamDataFetcher(method, ConversionService.SHARED, null, bound).get(environment) as Publisher
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                Mono.just(ExecutionResultImpl.newExecutionResult().data(events).build())
            }
        }
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        json.writeValueAsString(_) >> { args -> JsonOutput.toJson(args[0]) }
        GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
        configuration.execution.executor = 'none'
        def attributes = [:].asSynchronized()
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { args -> attributes[args[0].toString()] = args[1]; null }
        session.get(_, _) >> { args -> Optional.ofNullable(attributes[args[0].toString()]) }
        session.remove(_) >> { args -> attributes.remove(args[0].toString()); null }
        session.send(_) >> { args -> slowWrite(new JsonSlurper().parseText(args[0].toString()) as Map) }
        def handler = protocol == 'ws'
                ? new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), Mock(TaskScheduler), json, [], configuration,
                        Mock(ExecutorSelector), Mock(BeanContext))
                : new LibraryGraphQLApolloWsHandler(invocation, json, new ApolloWsConfiguration(), [], configuration,
                        Mock(ExecutorSelector), Mock(BeanContext))
        handler.onOpen(session, Mock(HttpRequest))
        handler.onMessage('{"type":"connection_init"}', session)
        written.clear()
        slowWriter = true
        new Rig(handler, session, protocol == 'ws')
    }

    /** The write of the session: instant for the messages of the handshake, pending until released afterwards. */
    private Mono<Void> slowWrite(Map message) {
        written << message
        if (!slowWriter) {
            return Mono.empty()
        }
        Sinks.Empty<Void> done = Sinks.empty()
        pending << done
        done.asMono().doOnCancel { cancelled << message; pending.remove(done) }
    }

    private static class Rig {
        final def handler
        final WebSocketSession session
        final boolean ws

        Rig(handler, WebSocketSession session, boolean ws) {
            this.handler = handler
            this.session = session
            this.ws = ws
        }

        void subscribe() {
            handler.onMessage(JsonOutput.toJson(ws
                    ? [id: '1', type: 'subscribe', payload: [query: 'subscription { n }']]
                    : [id: '1', type: 'start', payload: [query: 'subscription { n }']]), session)
        }

        void stop() {
            handler.onMessage(JsonOutput.toJson([id: '1', type: ws ? 'complete' : 'stop']), session)
        }
    }
}
