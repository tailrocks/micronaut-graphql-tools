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
import io.micronaut.graphql.tools.websocket.GraphQLConnectionInterceptor
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.json.JsonMapper
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.scheduling.executor.ExecutorSelector
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import spock.lang.Specification

/** A connection whose interceptors cannot decide is closed with 1011 on the graphql-transport-ws sub-protocol. */
class GraphQLWsInterceptorFailureSpec extends Specification {

    private static final String SUBSCRIBE = '{"id":"1","type":"subscribe","payload":{"query":"subscription { ticks }"}}'

    List<String> sent = []
    List<Integer> closed = []
    int executions = 0

    def "an Error thrown by an interceptor closes the connection with 1011 and acknowledges nothing"() {
        given:
        def (handler, session) = connect([{ throw new AssertionError('boom') } as GraphQLConnectionInterceptor])

        when:
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage(SUBSCRIBE, session)

        then:
        closed.first() == 1011
        sent.every { !it.contains('connection_ack') }
        executions == 0
    }

    def "a VirtualMachineError of an interceptor closes the connection with 1011 and is not swallowed"() {
        given:
        def (handler, session) = connect([{ throw new OutOfMemoryError('boom') } as GraphQLConnectionInterceptor])

        when:
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        thrown(OutOfMemoryError)
        closed == [1011]
        sent.isEmpty()
    }

    private List connect(List<GraphQLConnectionInterceptor> interceptors) {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        json.writeValueAsString(_) >> { Object value -> JsonOutput.toJson(value) }
        GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
        configuration.execution.executor = 'none'
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                executions++
                Mono.just(ExecutionResultImpl.newExecutionResult().build())
            }
        }
        def handler = new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), Mock(TaskScheduler),
                json, { Object body -> json.writeValueAsString(body.specification) } as GraphQLJsonSerializer, interceptors, configuration, Mock(ExecutorSelector), Mock(BeanContext))
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.close(_) >> { CloseReason reason -> closed << reason.code; null }
        session.send(_) >> { Object message -> sent << message.toString(); Mono.empty() }
        handler.onOpen(session, Mock(HttpRequest))
        [handler, session]
    }
}
