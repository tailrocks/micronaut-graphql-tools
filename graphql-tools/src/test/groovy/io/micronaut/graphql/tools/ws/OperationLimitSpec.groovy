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
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.GraphQLJsonSerializer
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration
import io.micronaut.context.BeanContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.json.JsonMapper
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.scheduling.executor.ExecutorSelector
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import spock.lang.Specification

import java.util.concurrent.CopyOnWriteArrayList

/**
 * {@code micronaut.graphql.tools.graphql-ws.max-operations}: a connection runs at most that many operations at once, the
 * next {@code subscribe} is answered with an {@code error} message and the connection stays open. The session is a
 * recording double and an operation runs until the spec finishes it, so no step waits on a clock.
 */
class OperationLimitSpec extends Specification {

    /** One sink for each operation that reached the invocation, in order: emitting finishes that operation. */
    List<Sinks.One<ExecutionResult>> running = new CopyOnWriteArrayList<>()

    /** While true, the invocation throws at once, as a custom invocation can, instead of returning a publisher. */
    volatile boolean invocationThrows

    def "without a limit a connection runs as many operations as the client starts"() {
        given:
        def client = connect(0)

        when:
        50.times { client.subscribe("op-${it}") }

        then:
        running.size() == 50
        client.errors().isEmpty()
        client.closeCodes.isEmpty()
    }

    def "past the limit a subscribe is answered with an error message of its id and the connection stays open"() {
        given:
        def client = connect(2)
        client.subscribe('a')
        client.subscribe('b')

        when:
        client.subscribe('c')

        then: 'the operation does not reach the invocation'
        running.size() == 2

        and: 'it is answered with one error message that ends it, the connection is not closed'
        client.errors().size() == 1
        client.errors()[0].id == 'c'
        client.errors()[0].payload.size() == 1
        client.errors()[0].payload[0].message == 'This connection already runs 2 operations, the most it may.'
        client.errors()[0].payload[0].extensions.code == 'TOO_MANY_OPERATIONS'
        client.closeCodes.isEmpty()
    }

    def "the operations that run are not touched by a rejection"() {
        given:
        def client = connect(1)
        client.subscribe('a')

        when:
        client.subscribe('b')
        running[0].tryEmitValue(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build())

        then: 'the first operation still delivers its result and completes'
        client.sent.collect { it.type + ':' + it.id } == ['error:b', 'next:a', 'complete:a']
    }

    def "an operation that the client completes frees its place, and a rejected id may be used again"() {
        given:
        def client = connect(1)
        client.subscribe('a')
        client.subscribe('b')
        assert client.errors()*.id == ['b']

        when:
        client.send('{"id":"a","type":"complete"}')
        client.subscribe('b')

        then:
        running.size() == 2
        client.errors()*.id == ['b']
        client.closeCodes.isEmpty()
    }

    def "an operation that ends by itself frees its place before the client reads its completion"() {
        given:
        def client = connect(1)
        client.subscribe('a')
        running[0].tryEmitValue(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build())

        when:
        client.subscribe('b')

        then:
        running.size() == 2
        client.errors().isEmpty()
    }

    def "a duplicate id closes the connection with 4409, also at the limit"() {
        given:
        def client = connect(1)
        client.subscribe('a')

        when:
        client.subscribe('a')

        then:
        client.closeCodes == [4409]
        client.errors().isEmpty()
    }

    def "the limit is counted for each connection"() {
        given:
        def first = connect(1)
        def second = connect(1)

        when:
        first.subscribe('a')
        second.subscribe('a')
        first.subscribe('b')

        then:
        running.size() == 2
        first.errors()*.id == ['b']
        second.errors().isEmpty()
    }

    def "an invocation that throws at once does not keep its place, and the client is answered with an error"() {
        given:
        def client = connect(1)
        invocationThrows = true

        when:
        client.subscribe('a')
        invocationThrows = false
        client.subscribe('b')

        then: 'the failed operation ended with the generic error, and its place was free for the next one'
        client.errors() == [[id: 'a', type: 'error', payload: [[message: 'Internal server error.']]]]
        running.size() == 1
        client.closeCodes.isEmpty()
    }

    def "a negative limit fails the configuration"() {
        when:
        new GraphQLToolsConfiguration.WsConfiguration().maxOperations = -1

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message == 'micronaut.graphql.tools.graphql-ws.max-operations must not be negative: -1'
    }

    private Client connect(int maxOperations) {
        GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
        configuration.execution.executor = 'none'
        configuration.graphqlWs.maxOperations = maxOperations
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        json.writeValueAsString(_) >> { args -> JsonOutput.toJson(args[0]) }
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                if (invocationThrows) {
                    throw new IllegalStateException('the invocation is not available')
                }
                def sink = Sinks.<ExecutionResult> one()
                running << sink
                sink.asMono()
            }
        }
        def handler = new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), Mock(TaskScheduler), json, { Object body -> json.writeValueAsString(body.specification) } as GraphQLJsonSerializer, [], configuration,
                Mock(ExecutorSelector), Mock(BeanContext))
        WebSocketSession session = Mock(WebSocketSession)
        def client = new Client(handler, session)
        session.isOpen() >> { client.open }
        session.put(_, _) >> { args -> client.attributes[args[0].toString()] = args[1]; null }
        session.get(_, _) >> { args -> Optional.ofNullable(client.attributes[args[0].toString()]) }
        session.remove(_) >> { args -> client.attributes.remove(args[0].toString()); null }
        session.send(_) >> { args -> client.sent << new JsonSlurper().parseText(args[0].toString()); Mono.empty() }
        session.close(_) >> { args ->
            CloseReason reason = args[0]
            client.closeCodes << reason.code
            client.open = false
            client.handler.onClose(client.session)
            null
        }
        handler.onOpen(session, Mock(HttpRequest))
        client.send('{"type":"connection_init"}')
        client.sent.clear()
        client
    }

    private static class Client {
        final LibraryGraphQLWsHandler handler
        final WebSocketSession session
        final Map<String, Object> attributes = [:].asSynchronized()
        final List<Map> sent = new CopyOnWriteArrayList<>()
        final List<Integer> closeCodes = new CopyOnWriteArrayList<>()
        volatile boolean open = true

        Client(LibraryGraphQLWsHandler handler, WebSocketSession session) {
            this.handler = handler
            this.session = session
        }

        void send(String message) {
            handler.onMessage(message, session)
        }

        void subscribe(String id) {
            send(JsonOutput.toJson([id: id, type: 'subscribe', payload: [query: '{ hello }']]))
        }

        List<Map> errors() {
            sent.findAll { it.type == 'error' }
        }
    }
}
