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

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLResponseBody
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse
import io.micronaut.context.annotation.Requires
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.json.JsonMapper
import io.micronaut.websocket.WebSocketSession
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks

import java.util.concurrent.CopyOnWriteArrayList

/**
 * A subscription whose source fails after some events, with a client that reads slowly: every write stays pending until the spec
 * releases it, so the events still wait in the pipeline of the handler when the error arrives. They are written first, in order, and
 * then the error ends the operation.
 */
class ErrorDeliverySpec extends AbstractSpec {

    static final String SPEC = 'ErrorDeliverySpec'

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

    static volatile Sinks.Many<Integer> source

    /** The messages that the handler handed to the session, in order. */
    List<Map> written = new CopyOnWriteArrayList<>()

    /** The writes that the session has not completed, oldest first. */
    List<Sinks.Empty<Void>> pending = new CopyOnWriteArrayList<>()

    /** The writes that the session cancelled. */
    List<Map> cancelled = new CopyOnWriteArrayList<>()

    boolean slowWriter

    def "#protocol: an error of the source is written after the events that came before it"() {
        given:
        source = Sinks.many().unicast().onBackpressureBuffer()
        startContext(SCHEMA, SPEC, ['graphql.graphql-ws.enabled'                   : true,
                                    'graphql.graphql-apollo-ws.enabled'            : true,
                                    'graphql.graphql-apollo-ws.keep-alive-enabled' : false,
                                    'micronaut.graphql.tools.execution.executor'   : 'none'])
        applicationContext.registerSingleton(JsonMapper, jsonMapper())
        def handler = applicationContext.getBean(protocol == 'ws' ? LibraryGraphQLWsHandler : LibraryGraphQLApolloWsHandler)
        def session = newSession()
        handler.onOpen(session, HttpRequest.GET('/graphql-ws'))
        handler.onMessage('{"type":"connection_init"}', session)
        written.clear()
        slowWriter = true
        handler.onMessage(JsonOutput.toJson([id: '1', type: start, payload: [query: 'subscription { n }']]), session)

        when:
        (1..5).each { source.tryEmitNext(it) }
        source.tryEmitError(new IllegalStateException('the source failed'))
        releaseWrites()

        then:
        written*.type == [data] * 5 + ['error']
        written.findAll { it.type == data }.collect { it.payload.data.n } == [1, 2, 3, 4, 5]
        cancelled.isEmpty()

        where:
        protocol | start       | data
        'ws'     | 'subscribe' | 'next'
        'apollo' | 'start'     | 'data'
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'spec.name', value = SPEC)
    static class Resolver {
        String hello() { 'world' }

        Publisher<Integer> n() {
            source.asFlux()
        }
    }

    /** Completes the writes in the order they were started, until none is left: each completion may start the next one. */
    private void releaseWrites() {
        while (!pending.isEmpty()) {
            pending.remove(0).tryEmitEmpty()
        }
    }

    /** The test classpath of this module has no JSON codec. */
    private JsonMapper jsonMapper() {
        def text = { Object value ->
            JsonOutput.toJson(value instanceof GraphQLApolloWsResponse
                    ? [type: value.type, id: value.id, payload: value.payload?.specification]
                    : value instanceof GraphQLResponseBody ? value.specification : value)
        }
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String message, Argument type -> new JsonSlurper().parseText(message) }
        json.writeValueAsString(_) >> { args -> text(args[0]) }
        json.writeValueAsBytes(_) >> { args -> text(args[0]).getBytes('UTF-8') }
        json
    }

    private WebSocketSession newSession() {
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { args -> attributes[args[0].toString()] = args[1]; null }
        session.get(_, _) >> { args -> Optional.ofNullable(attributes[args[0].toString()]) }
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
}
