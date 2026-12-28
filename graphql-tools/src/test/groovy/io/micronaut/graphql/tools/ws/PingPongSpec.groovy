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
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import spock.lang.Specification

/**
 * A client may send a payload with a ping, and the protocol lets the pong carry it back. The pong has no payload
 * when the ping has none.
 */
class PingPongSpec extends Specification {

    def "a pong echoes the payload of a ping"() {
        when:
        def sent = pingAndCollectPong(message)

        then:
        new JsonSlurper().parseText(sent) == expected

        where:
        message                                           | expected
        '{"type":"ping","payload":{"sequence":7,"tag":"x"}}' | [type: 'pong', payload: [sequence: 7, tag: 'x']]
        '{"type":"ping"}'                                 | [type: 'pong']
        '{"type":"ping","payload":"plain"}'               | [type: 'pong', payload: 'plain']
        '{"type":"ping","payload":null}'                  | [type: 'pong']
        '{"type":"ping","payload":[1,"a",null]}'          | [type: 'pong', payload: [1, 'a', null]]
        '{"type":"ping","payload":42}'                    | [type: 'pong', payload: 42]
        '{"type":"ping","payload":true}'                  | [type: 'pong', payload: true]
    }

    def "a pong has no payload key when the ping has none"() {
        when:
        def pong = new JsonSlurper().parseText(pingAndCollectPong('{"type":"ping"}'))

        then:
        !pong.containsKey('payload')
    }

    private String pingAndCollectPong(String message) {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        List<String> written = []
        json.writeValueAsString(_) >> { args -> def text = JsonOutput.toJson(args[0]); written << text; text }
        GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
        configuration.execution.executor = 'none'
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                Mono.just(ExecutionResultImpl.newExecutionResult().build())
            }
        }
        def handler = new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), Mock(TaskScheduler),
                json, { Object body -> json.writeValueAsString(body.specification) } as GraphQLJsonSerializer, [], configuration, Mock(ExecutorSelector), Mock(BeanContext))
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.send(_) >> Mono.empty()
        handler.onOpen(session, Mock(HttpRequest))
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage(message, session)
        return written.last()
    }
}
