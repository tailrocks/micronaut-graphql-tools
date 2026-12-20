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
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.config.PersistedQueryMode
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData
import io.micronaut.graphql.tools.internal.ws.ApolloWsConfiguration
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.json.JsonMapper
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import spock.lang.Specification

/** The messages of the deprecated Apollo {@code graphql-ws} sub-protocol, as {@code micronaut-graphql} 4 sent them. */
class ApolloProtocolSpec extends Specification {

    private static final String START = '{"id":"7","type":"start","payload":{"query":"{ hello }"}}'

    List<Map> sent = []
    List<GraphQLInvocationData> received = []
    Closure<Publisher<ExecutionResult>> execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build()) }
    boolean keepAlive = true
    PersistedQueryMode persistedMode = PersistedQueryMode.OFF

    def "connection_init is answered with connection_ack and, with the keep-alive on, ka"() {
        given:
        keepAlive = keepAliveOn

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        sent*.type == (keepAliveOn ? ['connection_ack', 'ka'] : ['connection_ack'])

        where:
        keepAliveOn << [true, false]
    }

    def "a start of a query is answered with data and complete, with the id of the operation"() {
        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage(START, session)

        then:
        sent*.type == ['data', 'complete']
        sent*.id == ['7', '7']
        sent[0].payload == [data: [hello: 'world']]
    }

    def "a result with errors is an error message, and a start without a query is an error with the id"() {
        given:
        execution = { Mono.just(ExecutionResultImpl.newExecutionResult().addError(graphql.GraphqlErrorBuilder.newError().message('boom').build()).build()) }

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage(START, session)
        handler.onMessage('{"id":"8","type":"start","payload":{}}', session)

        then:
        sent*.type == ['error', 'complete', 'error']
        sent*.id == ['7', '7', '8']
    }

    def "a start with a persistedQuery extension and an empty or no query reaches the invocation, and one without the extension is an error"() {
        given:
        persistedMode = mode

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage('{"id":"7","type":"start","payload":{' + member + '"extensions":{"persistedQuery":{"version":1,"sha256Hash":"' + '0' * 64 + '"}}}}', session)

        then:
        sent*.type == ['data', 'complete']
        received.size() == 1
        received[0].query == ''
        received[0] instanceof ExtensionsInvocationData
        received[0].extensions.persistedQuery.sha256Hash == '0' * 64

        when: 'an empty query without the extension, or with a null one, is refused as before'
        sent.clear()
        handler.onMessage('{"id":"8","type":"start","payload":{"query":"","extensions":{"persistedQuery":null}}}', session)
        handler.onMessage('{"id":"9","type":"start","payload":{"query":""}}', session)

        then:
        sent*.type == ['error', 'error']
        received.size() == 1

        where:
        [mode, member] << [[PersistedQueryMode.APQ, PersistedQueryMode.ALLOW_LIST], ['"query":"",', '']].combinations()
    }

    def "with persisted queries off a start without a query is an error, whatever its extensions say"() {
        given:
        def hash = '{"persistedQuery":{"version":1,"sha256Hash":"' + '0' * 64 + '"}}'

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage('{"id":"7","type":"start","payload":{"extensions":' + hash + '}}', session)
        handler.onMessage('{"id":"8","type":"start","payload":{"query":"","extensions":' + hash + '}}', session)

        then:
        sent*.type == ['error', 'error']
        sent*.id == ['7', '8']
        received.isEmpty()
    }

    def "a subscription sends data for each event and complete at its end, and stop cancels it with a complete"() {
        given:
        def events = Flux.just(ExecutionResultImpl.newExecutionResult().data([tick: 1]).build(),
                ExecutionResultImpl.newExecutionResult().data([tick: 2]).build())
        execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data(events).build()) }

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage(START, session)

        then:
        sent*.type == ['data', 'data', 'complete']
        sent*.payload.take(2) == [[data: [tick: 1]], [data: [tick: 2]]]

        when: 'a stop of an operation that is not running sends nothing'
        sent.clear()
        handler.onMessage('{"id":"7","type":"stop"}', session)

        then:
        sent.isEmpty()
    }

    def "the extensions of a start payload reach the invocation data, and a member that is not an object is ignored"() {
        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage('{"id":"7","type":"start","payload":{"query":"{ hello }"' + member + '}}', session)

        then:
        sent*.type == ['data', 'complete']
        received.size() == 1
        (received[0] instanceof ExtensionsInvocationData ? received[0].extensions : [:]) == expected
        received[0] instanceof ExtensionsInvocationData == carries

        where:
        member                                   | expected                      | carries
        ',"extensions":{"persisted":{"v":1}}'    | [persisted: [v: 1]]           | true
        ',"extensions":[1]'                      | [:]                           | false
        ',"extensions":"text"'                   | [:]                           | false
        ',"extensions":{}'                       | [:]                           | false
        ',"extensions":null'                     | [:]                           | false
        ''                                       | [:]                           | false
    }

    def "a message that is not a known type is answered with connection_error"() {
        when:
        def (handler, session) = connect()
        handler.onMessage(message, session)

        then:
        sent*.type == ['connection_error']

        where:
        message << ['{"type":"nope"}', '{"id":"1"}', 'not json']
    }

    private List connect() {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        json.writeValueAsString(_) >> { args -> def text = JsonOutput.toJson(args[0]); sent << (new JsonSlurper().parseText(text) as Map); text }
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                received << data
                execution()
            }
        }
        ApolloWsConfiguration configuration = new ApolloWsConfiguration()
        configuration.keepAliveEnabled = keepAlive
        GraphQLToolsConfiguration toolsConfiguration = new GraphQLToolsConfiguration()
        toolsConfiguration.persistedQueries.mode = persistedMode
        def handler = new LibraryGraphQLApolloWsHandler(invocation, json, configuration, toolsConfiguration)
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.send(_) >> Mono.empty()
        handler.onOpen(session, Mock(HttpRequest))
        [handler, session]
    }
}
