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

import graphql.ExecutionResult
import graphql.ExecutionResultImpl
import graphql.GraphQLContext
import graphql.GraphQLError
import graphql.GraphqlErrorBuilder
import graphql.GraphqlErrorException
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.GraphQLResponseBody
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.type.Argument
import io.micronaut.core.convert.value.ConvertibleValues
import io.micronaut.core.order.Ordered
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.json.JsonMapper
import io.micronaut.json.tree.JsonNode
import io.micronaut.websocket.WebSocketSession
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.Disposable
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.NonBlocking
import reactor.core.scheduler.Schedulers
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * With an executor, a {@code GraphQLErrorsCustomizer} never runs on a thread that must not block. The executor of this
 * spec runs a task to its end before {@code execute} returns, so the operation is done before its result is subscribed
 * to, by a thread of the parallel scheduler here, as an event loop thread does in a server.
 */
class ErrorsCustomizerThreadSpec extends AbstractSpec {

    static final String SPEC_NAME = 'ErrorsCustomizerThreadSpec'

    /** One entry for each call: whether the thread must not block, and the messages that the customizer got. */
    static final List<List> CALLS = new CopyOnWriteArrayList<>()
    static volatile boolean rejecting
    /** When set, the executor keeps the tasks here and runs none. */
    static volatile List<Runnable> waiting
    static volatile ExecutorService fields
    static volatile CompletableFuture<String> late
    static volatile CompletableFuture<Boolean> delivered

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  hello: String
  boom: String
  onParallel: String
  hang: String
}

type Subscription {
  events: Event
  broken: String
  many: Item
  held: Event
}

type Item {
  value: Int
}

type Event {
  bad: String
  late: String
}
"""

    void setup() {
        CALLS.clear()
        rejecting = false
        waiting = null
    }

    private void start(Map config = [:]) {
        startContext(SCHEMA, SPEC_NAME, ['micronaut.graphql.tools.execution.executor': 'joining', 'graphql.graphql-ws.enabled': true] + config)
    }

    private ExecutionResult executeFromParallel(String query, String operationName = null) {
        LibraryGraphQLInvocation invocation = applicationContext.getBean(LibraryGraphQLInvocation)
        Mono.from(invocation.invoke(new GraphQLInvocationData(query, operationName, [:]), null, null))
                .subscribeOn(Schedulers.parallel())
                .block(Duration.ofSeconds(10))
    }

    void "the customizers run once, in order, on a thread that may block: #what"() {
        given:
        start(config)
        rejecting = rejected

        when:
        ExecutionResult result = executeFromParallel(query, operationName)

        then:
        result.errors*.message.every { it.endsWith(' first second') }
        result.errors.size() == 1
        CALLS*.get(0) == [false, false]
        CALLS*.get(1).every { it.size() == 1 }
        !CALLS[0][1][0].endsWith(' first')
        CALLS[1][1][0].endsWith(' first')

        where:
        what                                      | query              | operationName | rejected | config
        'a validation error'                      | '{ nope }'         | null          | false    | [:]
        'a syntax error'                          | '{'                | null          | false    | [:]
        'an exception of a resolver'              | '{ boom }'         | null          | false    | [:]
        'a contributor that refuses'              | 'query No { hello }' | 'No'        | false    | [:]
        'a field that completes on such a thread' | '{ onParallel }'   | null          | false    | [:]
        'an operation that the executor rejects'  | '{ hello }'        | null          | true     | [:]
        'a timeout'                               | '{ hang }'         | null          | false    | ['micronaut.graphql.tools.execution.timeout': '500ms']
    }

    void "a response without errors calls no customizer"() {
        given:
        start()

        expect:
        executeFromParallel('{ hello }').data == [hello: 'world']
        CALLS.empty
    }

    void "a call that waits for the executor is skipped when the subscriber is gone: #cancelled"() {
        given:
        start()
        waiting = new CopyOnWriteArrayList<>()
        LibraryGraphQLInvocation invocation = applicationContext.getBean(LibraryGraphQLInvocation)
        GraphQLExecutionRequest request = invocation.rejected(new GraphQLInvocationData('{ hello }', null, [:]),
                GraphQLTransport.WEBSOCKET, null, ConvertibleValues.empty())
        ExecutionResult result = ExecutionResultImpl.newExecutionResult().addError(GraphqlErrorBuilder.newError().message('bad').build()).build()
        List<ExecutionResult> received = new CopyOnWriteArrayList<>()

        when:
        Disposable subscriber = Mono.defer { invocation.customizeErrorsWhereAllowed(result, request) }
                .subscribeOn(Schedulers.parallel())
                .subscribe { received << it }
        new PollingConditions(timeout: 10).eventually {
            assert waiting.size() == 1
        }
        if (cancelled) {
            subscriber.dispose()
        }
        waiting[0].run()

        then:
        CALLS.size() == calls
        received*.errors*.message == messages

        where:
        cancelled | calls | messages
        true      | 0     | []
        false     | 2     | [['bad first second']]
    }

    void "without an executor the customizers run on the thread that has the result, as before"() {
        given:
        start(['micronaut.graphql.tools.execution.executor': 'none'])

        when:
        executeFromParallel('{ nope }')

        then:
        CALLS*.get(0) == [true, true]
    }

    /** Opens a graphql-transport-ws connection, subscribes to the field and returns what the server sends. */
    private List<String> subscribe(String field) {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String source, Argument type -> new JsonSlurper().parseText(source) }
        // a message with a null in it is written as a tree
        json.writeValueToTree(_) >> { List arguments ->
            def value = arguments[0]
            value instanceof Number ? JsonNode.createNumberNode(value.intValue()) : JsonNode.createStringNode(value.toString())
        }
        def text = { Object value ->
            JsonOutput.toJson(value instanceof JsonNode ? plain(value) : value instanceof GraphQLResponseBody ? value.specification : value)
        }
        json.writeValueAsString(_) >> { List arguments -> text(arguments[0]) }
        json.writeValueAsBytes(_) >> { List arguments -> text(arguments[0]).getBytes('UTF-8') }
        applicationContext.registerSingleton(JsonMapper, json)
        LibraryGraphQLWsHandler handler = applicationContext.getBean(LibraryGraphQLWsHandler)
        def attributes = [:]
        List<String> sent = new CopyOnWriteArrayList<>()
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.send(_) >> { List arguments -> sent << arguments[0].toString(); Mono.empty() }
        handler.onOpen(session, Mock(HttpRequest))
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"subscription { ' + field + ' }"}}', session)
        sent
    }

    void "the errors of a subscription are customized on a thread that may block: #what"() {
        given:
        start()

        when:
        List<String> sent = subscribe(field)

        then:
        new PollingConditions(timeout: 10).eventually {
            assert sent.collect { new JsonSlurper().parseText(it).type } == types
        }
        CALLS.size() == 2 * errors
        CALLS.every { !it[0] }
        sent.findAll { it.contains(' first second') }.size() == errors

        where:
        what                       | field    | errors | types
        'events with errors'       | 'events { bad }' | 3      | ['connection_ack', 'next', 'next', 'next', 'complete']
        'a source that fails'      | 'broken'         | 1      | ['connection_ack', 'next', 'error']
    }

    static Object plain(JsonNode node) {
        if (node.object) {
            return node.entries().collectEntries { [(it.key): plain(it.value)] }
        }
        node.array ? node.values().collect { plain(it) } : node.value
    }

    void "an event whose field ends where the executor takes no more work is customized on a thread that may block"() {
        given:
        start()
        late = new CompletableFuture<String>()
        List<String> sent = subscribe('held { late }')

        when: 'the field fails on a thread that must not block, and the executor does not take its end'
        rejecting = true
        Schedulers.parallel().schedule { late.completeExceptionally(new IllegalStateException('late')) }

        then:
        new PollingConditions(timeout: 10).eventually {
            assert sent.collect { new JsonSlurper().parseText(it).type } == ['connection_ack', 'next']
        }
        CALLS.size() == 2
        CALLS.every { !it[0] }
        sent.any { it.contains(' first second') }
    }

    void "the Apollo endpoint keeps every event of a subscription with asynchronous fields, in order"() {
        given:
        start(['graphql.graphql-apollo-ws.enabled': true, 'graphql.graphql-apollo-ws.keep-alive-enabled': false])
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String source, Argument type -> new JsonSlurper().parseText(source) }
        def text = { Object value -> JsonOutput.toJson(value instanceof GraphQLResponseBody ? value.specification : value) }
        json.writeValueAsString(_) >> { List arguments -> text(arguments[0]) }
        json.writeValueAsBytes(_) >> { List arguments -> text(arguments[0]).getBytes('UTF-8') }
        applicationContext.registerSingleton(JsonMapper, json)
        LibraryGraphQLApolloWsHandler handler = applicationContext.getBean(LibraryGraphQLApolloWsHandler)
        def attributes = [:]
        List<Map> sent = new CopyOnWriteArrayList<>()
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.send(_) >> { List arguments ->
            sent << (new JsonSlurper().parseText(arguments[0].toString()) as Map)
            if (sent.count { it.type == 'data' } == 300) {
                delivered.complete(true)
            }
            Mono.empty()
        }
        delivered = new CompletableFuture<Boolean>()
        fields = Executors.newFixedThreadPool(8)

        when:
        handler.onOpen(session, HttpRequest.GET('/graphql-ws'))
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"start","payload":{"query":"subscription { many { value } }"}}', session)

        then:
        new PollingConditions(timeout: 30).eventually {
            assert sent.any { it.type == 'complete' }
        }
        sent.findAll { it.type == 'data' }.collect { it.payload.data.many.value as int } == (1..300).toList()

        cleanup:
        fields?.shutdownNow()
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String hello() {
            'world'
        }

        String boom() {
            throw new IllegalStateException('boom')
        }

        Mono<String> onParallel() {
            Mono.delay(Duration.ofMillis(100), Schedulers.parallel()).map { throw new IllegalStateException('late') }
        }

        java.util.concurrent.CompletionStage<String> hang() {
            new java.util.concurrent.CompletableFuture<String>()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @io.micronaut.graphql.tools.annotation.GraphQLRootResolver
    static class Subscription {
        Publisher<Event> events() {
            Flux.range(1, 3).map { new Event() }.publishOn(Schedulers.parallel())
        }

        Publisher<Event> held() {
            Flux.just(new Event()).concatWith(Flux.never())
        }

        Publisher<Item> many() {
            // completes after the last event is sent: graphql-java before 26 can otherwise leave the operation without an end
            Flux.range(1, 300).map { new Item(it) }.concatWith(Mono.fromFuture(delivered).then(Mono.<Item> empty()))
        }

        Publisher<String> broken() {
            Flux.just('one').publishOn(Schedulers.parallel()).concatWith(Flux.error(new IllegalStateException('broken')))
        }
    }

    @io.micronaut.core.annotation.Introspected
    @io.micronaut.graphql.tools.annotation.GraphQLType
    static class Event {
        CompletableFuture<String> getLate() {
            ErrorsCustomizerThreadSpec.late
        }

        String getBad() {
            throw new IllegalStateException('bad event')
        }
    }

    @io.micronaut.core.annotation.Introspected
    @io.micronaut.graphql.tools.annotation.GraphQLType
    static class Item {
        private final int number

        Item(int number) {
            this.number = number
        }

        CompletableFuture<Integer> getValue() {
            int value = number
            CompletableFuture.supplyAsync({ value } as java.util.function.Supplier<Integer>, ErrorsCustomizerThreadSpec.fields)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class Refusing implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            if (request.executionInput.operationName == 'No') {
                throw GraphqlErrorException.newErrorException().message('no').build()
            }
        }
    }

    static List<GraphQLError> mark(List<GraphQLError> errors, String mark) {
        CALLS << [Thread.currentThread() instanceof NonBlocking, errors*.message]
        errors.collect { GraphqlErrorBuilder.newError().message(it.message + mark).build() }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class First implements GraphQLErrorsCustomizer, Ordered {
        final int order = 1

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            mark(errors, ' first')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    static class Second implements GraphQLErrorsCustomizer, Ordered {
        final int order = 2

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            mark(errors, ' second')
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class Pools {
        @Singleton
        @Named('joining')
        ExecutorService joining() {
            new AbstractExecutorService() {
                @Override
                void execute(Runnable command) {
                    if (rejecting) {
                        throw new RejectedExecutionException('full')
                    }
                    if (waiting != null) {
                        waiting << command
                        return
                    }
                    Thread thread = new Thread(command)
                    thread.start()
                    thread.join(10_000)
                }

                @Override
                void shutdown() {
                }

                @Override
                List<Runnable> shutdownNow() {
                    []
                }

                @Override
                boolean isShutdown() {
                    false
                }

                @Override
                boolean isTerminated() {
                    false
                }

                @Override
                boolean awaitTermination(long timeout, TimeUnit unit) {
                    true
                }
            }
        }
    }
}
