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
import graphql.GraphQLError
import graphql.schema.DataFetcher
import graphql.schema.DataFetchingEnvironment
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.GraphQLJsonSerializer
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration
import io.micronaut.context.BeanContext
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.convert.value.ConvertibleValues
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.WsConfiguration.OverflowPolicy
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.graphql.tools.execution.GraphQLTransport
import io.micronaut.graphql.tools.internal.execution.ExecutionState
import io.micronaut.graphql.tools.internal.execution.StreamDataFetcher
import io.micronaut.graphql.tools.internal.execution.StreamDataFetcher.PendingEvents
import io.micronaut.graphql.tools.internal.ws.ApolloWsConfiguration
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.context.ServerRequestContext
import io.micronaut.json.JsonMapper
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.scheduling.executor.ExecutorSelector
import io.micronaut.websocket.WebSocketSession
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import reactor.core.scheduler.NonBlocking

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

/**
 * {@code max-pending-events} with the policy {@code error}: the events that were held when the bound was reached are written
 * first, in order, and then the error ends the operation. {@code PendingEventsSpec} checks the bound alone; this checks it
 * through the handlers of both protocols, with a client that reads slowly: every write stays pending until the spec releases it, so
 * events queue up in the pipeline of the handler, and an error that reached that pipeline at once would discard them and cancel
 * the write in progress.
 */
class OverflowDeliverySpec extends AbstractSpec {

    static final String SPEC = 'OverflowDeliverySpec'

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  hello: String
}

type Subscription {
  n: Int
}
"""

    /** What the customizers of the application saw, one entry for each call. */
    static final List<Map<String, Object>> CUSTOMIZED = Collections.synchronizedList([])

    /** The source of the subscription that the application runs. */
    static volatile Sinks.Many<Integer> appSource
    static final String OPERATIONS_THREAD = 'overflow-operations'
    static final AtomicBoolean APP_SOURCE_CANCELLED = new AtomicBoolean()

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

        then: 'the source is cancelled, the write in progress, which the socket holds already, is not, and no event is written after it'
        sourceCancelled.get()
        cancelled.isEmpty()
        written*.type.count(data) == 1
        !written*.type.contains('error')

        where:
        protocol | data
        'ws'     | 'next'
        'apollo' | 'data'
    }

    def "#protocol: with the executor of the operations between the bound and the writer, the held events are still written in order before the error"() {
        given:
        def client = connect(protocol, new PendingEvents(2, OverflowPolicy.ERROR), Executors.newFixedThreadPool(2))
        client.subscribe()

        when: 'the source pushes events until the bound cancels it, while the client reads nothing'
        def emitted = emitUntilCancelled()

        and: 'the client reads everything'
        releaseUntilError()
        assert written && written.last().type == 'error'

        then:
        emitted.size() > 3
        sourceCancelled.get()

        and: 'every event before the one that found the bound reached was written, in order, and then the error ended the operation'
        written*.type == [data] * (emitted.size() - 1) + ['error']
        written.findAll { it.type == data }.collect { it.payload.data.n } == (1..<emitted.size()).toList()
        cancelled.isEmpty()

        cleanup:
        client?.executor?.shutdownNow()

        where:
        protocol | data
        'ws'     | 'next'
        'apollo' | 'data'
    }

    def "graphql-transport-ws: the customizers of the overflow error run on the executor of the operations, in its context, not on the thread that completes the last write"() {
        given:
        startContext(SCHEMA, SPEC, ['graphql.graphql-ws.enabled'                          : true,
                                    'micronaut.graphql.tools.graphql-ws.max-pending-events': 2,
                                    'micronaut.graphql.tools.execution.executor'           : 'overflow-ops'])
        CUSTOMIZED.clear()
        appSource = Sinks.many().unicast().onBackpressureBuffer()
        APP_SOURCE_CANCELLED.set(false)
        HttpRequest<?> upgrade = HttpRequest.GET('/graphql-ws')
        def session = newSession()
        def handler = applicationContext.getBean(LibraryGraphQLWsHandler)
        handler.onOpen(session, upgrade)
        handler.onMessage('{"type":"connection_init"}', session)
        written.clear()
        slowWriter = true
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"subscription { n }"}}', session)

        when: 'the source pushes events until the bound cancels it, while the client reads nothing'
        int n = 0
        while (!APP_SOURCE_CANCELLED.get() && n < LIMIT) {
            appSource.tryEmitNext(++n)
        }

        and: 'the client reads everything on a thread of an event loop, which completes the last write'
        def loop = new LoopThread({ releaseUntilError() })
        loop.start()
        loop.join()
        assert written && written.last().type == 'error'

        then: 'the held events were written in order, and then the overflow error'
        written.size() > 2
        written*.type == ['next'] * (written.size() - 1) + ['error']
        written.findAll { it.type == 'next' }.collect { it.payload.data.n } == (1..<written.size()).toList()
        written.last().payload[0].extensions.code == 'SUBSCRIPTION_OVERFLOW'

        and: 'the customizer ran once, off the thread of the writer, on a thread that may block, with the request of the connection'
        CUSTOMIZED.size() == 1
        CUSTOMIZED[0].thread.startsWith(OPERATIONS_THREAD)
        CUSTOMIZED[0].nonBlocking == false
        CUSTOMIZED[0].current.is(upgrade)
    }

    private static class LoopThread extends Thread implements NonBlocking {
        static final String NAME = 'writer-loop'

        LoopThread(Runnable task) {
            super(task, NAME)
        }
    }

    /** A plain executor that propagates nothing itself: the library must install the context of the operation. */
    @Factory
    @Requires(property = 'spec.name', value = SPEC)
    static class OperationsExecutor {
        @Bean(preDestroy = 'shutdownNow')
        @Singleton
        @Named('overflow-ops')
        ExecutorService operations() {
            Executors.newSingleThreadExecutor { task -> new Thread(task, OPERATIONS_THREAD) }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC)
    static class Recorder implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            throw new UnsupportedOperationException('the library calls the form with the request')
        }

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors, GraphQLExecutionRequest request) {
            CUSTOMIZED << [thread     : Thread.currentThread().name,
                           nonBlocking: Thread.currentThread() instanceof NonBlocking,
                           current    : ServerRequestContext.currentRequest().orElse(null)]
            errors
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'spec.name', value = SPEC)
    static class Resolver {
        String hello() { 'world' }

        Publisher<Integer> n() {
            appSource.asFlux().doOnCancel { APP_SOURCE_CANCELLED.set(true) }
        }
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

    /**
     * Completes the writes as they start until the {@code error} message is written, for a pipeline that hops to an executor: each
     * completion starts the next write on another thread, so one pass does not reach the end. Gives up after 20 seconds.
     */
    private void releaseUntilError() {
        long end = System.nanoTime() + 20_000_000_000L
        while (System.nanoTime() < end) {
            releaseWrites()
            if (written && written.last().type == 'error' && pending.isEmpty()) {
                return
            }
            // a client that reads slowly: the pipeline settles, the end of the events included, before the next write completes
            Thread.sleep(2)
        }
    }

    /** The errors of an {@code error} message; the Apollo protocol's has no payload. */
    private static List<Map> errorOf(Map message) {
        message.payload ?: []
    }

    private Rig connect(String protocol, PendingEvents bound, ExecutorService executor = null) {
        def state = new ExecutionState(PropagatedContext.empty(), GraphQLTransport.WEBSOCKET, null, null, ConvertibleValues.empty(), executor, null)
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
        WebSocketSession session = newSession()
        def handler = protocol == 'ws'
                ? new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), Mock(TaskScheduler), json, { Object body -> json.writeValueAsString(body.specification) } as GraphQLJsonSerializer, [], configuration,
                        Mock(ExecutorSelector), Mock(BeanContext))
                : new LibraryGraphQLApolloWsHandler(invocation, json, { Object body -> json.writeValueAsString(body.specification) } as GraphQLJsonSerializer, new ApolloWsConfiguration(), java.time.Duration.ofSeconds(15), Mock(TaskScheduler), [], configuration,
                        Mock(ExecutorSelector), Mock(BeanContext))
        handler.onOpen(session, Mock(HttpRequest))
        handler.onMessage('{"type":"connection_init"}', session)
        written.clear()
        slowWriter = true
        new Rig(handler, session, protocol == 'ws', executor)
    }

    private WebSocketSession newSession() {
        def attributes = [:].asSynchronized()
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { args -> attributes[args[0].toString()] = args[1]; null }
        session.get(_, _) >> { args -> Optional.ofNullable(attributes[args[0].toString()]) }
        session.remove(_) >> { args -> attributes.remove(args[0].toString()); null }
        session.send(_) >> { args -> slowWrite(new JsonSlurper().parseText(args[0].toString()) as Map) }
        session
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
        final ExecutorService executor

        Rig(handler, WebSocketSession session, boolean ws, ExecutorService executor) {
            this.handler = handler
            this.session = session
            this.ws = ws
            this.executor = executor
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
