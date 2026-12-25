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
import graphql.GraphqlErrorBuilder
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.GraphQLJsonSerializer
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration
import io.micronaut.context.BeanContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.config.PersistedQueryMode
import io.micronaut.graphql.tools.execution.GraphQLExecutionErrors
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData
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
import spock.lang.Specification

/**
 * The payload of a {@code subscribe} message of {@code graphql-transport-ws} (#1839): a payload that names its query by a hash
 * has no {@code query} member to give, which the handler accepts only when a persisted-query mode is on.
 */
class PersistedQueryPayloadSpec extends Specification {

    private static final String HASH = '{"persistedQuery":{"version":1,"sha256Hash":"' + '0' * 64 + '"}}'

    List<String> sent = []
    List<Integer> closed = []
    List<GraphQLInvocationData> received = []
    Closure<Publisher<ExecutionResult>> execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build()) }

    def "with a mode on a subscribe with the extension and an empty or no query reaches the invocation"() {
        when:
        def (handler, session) = connect(mode)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{' + member + '"extensions":' + HASH + '}}', session)

        then:
        closed == []
        received.size() == 1
        received[0].query == ''
        received[0] instanceof ExtensionsInvocationData

        where:
        [mode, member] << [[PersistedQueryMode.APQ, PersistedQueryMode.ALLOW_LIST], ['"query":"",', '']].combinations()
    }

    def "with persisted queries off the payload rules are the strict ones"() {
        when:
        def (handler, session) = connect(PersistedQueryMode.OFF)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"extensions":' + HASH + '}}', session)

        then: 'a payload without a query is an invalid message, the extension notwithstanding'
        closed == [4400]
        received.isEmpty()
    }

    def "with persisted queries off an empty query with the extension still reaches the invocation, as before"() {
        when:
        def (handler, session) = connect(PersistedQueryMode.OFF)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"","extensions":' + HASH + '}}', session)

        then:
        closed == []
        received.size() == 1
    }

    def "with a mode on a payload without a query and without the extension is an invalid message"() {
        when:
        def (handler, session) = connect(PersistedQueryMode.ALLOW_LIST)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"extensions":{"persistedQuery":null}}}', session)

        then:
        closed == [4400]
        received.isEmpty()
    }

    def "a persisted-query failure of the invocation is an error message with its code, and no operation is left running"() {
        given:
        execution = {
            Mono.just(ExecutionResultImpl.newExecutionResult()
                    .addError(GraphqlErrorBuilder.newError().message('refused')
                            .extensions([code: GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED]).build()).build())
        }

        when:
        def (handler, session) = connect(PersistedQueryMode.ALLOW_LIST)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"{ hello }"}}', session)

        then:
        closed == []
        def messages = sent.collect { new JsonSlurper().parseText(it) }.findAll { it.type != 'connection_ack' }
        messages.size() == 1
        messages[0].type == 'error'
        messages[0].id == '1'
        messages[0].payload[0].extensions.code == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
    }

    private List connect(PersistedQueryMode mode) {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        json.writeValueAsString(_) >> { args -> JsonOutput.toJson(args[0]) }
        GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
        configuration.execution.executor = 'none'
        configuration.persistedQueries.mode = mode
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                received << data
                execution()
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
        session.close(_) >> { CloseReason reason -> closed << reason.code; null }
        session.send(_) >> { args -> sent.add(args[0].toString()); Mono.empty() }
        handler.onOpen(session, Mock(HttpRequest))
        [handler, session]
    }
}
