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

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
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
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import spock.lang.Specification

import java.util.concurrent.ScheduledFuture

/**
 * What one connection can make the server keep and write: the running operations, the answers that are not written yet, and
 * the lines of the log. The writes of this session end when the test says so, as those to a client that does not read.
 */
class ConnectionBoundsSpec extends Specification {

    GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
    List<String> sent = []
    List<Sinks.Empty<Void>> writes = []
    List<Integer> closed = []
    List<Runnable> timers = []
    boolean reading = true
    Closure<Publisher<ExecutionResult>> execution = { Mono.never() }

    def "a connection runs 100 operations at once unless it is configured otherwise"() {
        given:
        def (handler, session) = connect()

        when:
        (1..101).each { handler.onMessage(subscribe("$it"), session) }

        then:
        sent.size() == 2
        def refusal = new JsonSlurper().parseText(sent.last())
        refusal.id == '101'
        refusal.type == 'error'
        refusal.payload[0].extensions.code == 'TOO_MANY_OPERATIONS'
        closed == []
    }

    def "a limit of 0 removes the limit of operations"() {
        given:
        configuration.graphqlWs.maxOperations = 0
        def (handler, session) = connect()

        when:
        (1..200).each { handler.onMessage(subscribe("$it"), session) }

        then:
        sent.size() == 1
    }

    def "while the answers wait above the bound the reading pauses, and goes on once they are written"() {
        given:
        configuration.graphqlWs.maxUnsentCharacters = 100
        def (handler, session) = connect()
        reading = false

        when: 'a ping whose pong is within the bound'
        def within = handler.onMessage('{"type":"ping"}', session)

        then:
        within == null

        when: 'a pong that goes over it'
        boolean resumed = false
        def paused = handler.onMessage('{"type":"ping","payload":"' + 'x' * 100 + '"}', session)
        Mono.from(paused).doOnSuccess { resumed = true }.subscribe()

        then:
        !resumed
        closed == []
        timers.size() == 1

        when:
        writes.each { it.tryEmitEmpty() }

        then:
        resumed
    }

    def "answers that stay above the bound close the connection"() {
        given:
        configuration.graphqlWs.maxUnsentCharacters = 100
        def (handler, session) = connect()
        reading = false
        handler.onMessage('{"type":"ping","payload":"' + 'x' * 100 + '"}', session)

        when:
        timers.first().run()

        then:
        closed == [1008]
    }

    def "one long answer does not close at once, a second one far above the bound does"() {
        given:
        configuration.graphqlWs.maxUnsentCharacters = 100
        def (handler, session) = connect()
        reading = false
        String ping = '{"type":"ping","payload":"' + 'x' * 1000 + '"}'

        when:
        handler.onMessage(ping, session)

        then:
        closed == []

        when:
        handler.onMessage(ping, session)

        then:
        closed == [1008]
    }

    def "the timer of an earlier time above the bound closes nothing"() {
        given:
        configuration.graphqlWs.maxUnsentCharacters = 100
        def (handler, session) = connect()
        reading = false
        String ping = '{"type":"ping","payload":"' + 'x' * 100 + '"}'
        handler.onMessage(ping, session)
        writes.each { it.tryEmitEmpty() }
        handler.onMessage(ping, session)

        when: 'the first timer had started before it was cancelled'
        timers.first().run()

        then:
        closed == []

        when:
        timers.last().run()

        then:
        closed == [1008]
    }

    def "a written answer no longer counts when the next one is queued on its completion"() {
        given:
        configuration.graphqlWs.maxUnsentCharacters = 100
        def event = ExecutionResultImpl.newExecutionResult().data([text: 'x' * 1000]).build()
        execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data(Flux.just(event, event)).build()) }
        def (handler, session) = connect()
        reading = false
        handler.onMessage(subscribe('1'), session)

        when:
        writes.last().tryEmitEmpty()

        then:
        writes.size() == 2
        closed == []
    }

    def "the log holds neither the id of the client nor the text of a failure"() {
        given:
        Logger log = LoggerFactory.getLogger(LibraryGraphQLWsHandler) as Logger
        ListAppender<ILoggingEvent> appender = new ListAppender<>()
        appender.start()
        log.addAppender(appender)
        execution = { Mono.error(new IllegalStateException('the-text-of-the-failure')) }
        def (handler, session) = connect()

        when:
        handler.onMessage(subscribe('the-id-of-the-client'), session)

        then:
        appender.list*.formattedMessage == ['An operation of a WebSocket connection failed: java.lang.IllegalStateException']
        appender.list*.throwableProxy == [null]

        cleanup:
        log.detachAppender(appender)
    }

    private static String subscribe(String id) {
        '{"id":"' + id + '","type":"subscribe","payload":{"query":"{ hello }"}}'
    }

    private List connect() {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        configuration.execution.executor = 'none'
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                execution()
            }
        }
        TaskScheduler scheduler = Mock(TaskScheduler)
        scheduler.schedule(_ as java.time.Duration, _ as Runnable) >> { java.time.Duration delay, Runnable task ->
            if (delay == configuration.graphqlWs.unsentTimeout) {
                timers << task
            }
            Mock(ScheduledFuture)
        }
        def handler = new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), scheduler,
                json, { Object body -> JsonOutput.toJson(body.specification) } as GraphQLJsonSerializer, [], configuration,
                Mock(ExecutorSelector), Mock(BeanContext))
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.close(_) >> { CloseReason reason -> closed << reason.code; null }
        session.send(_) >> { String message ->
            sent << message
            if (reading) {
                return Mono.empty()
            }
            Sinks.Empty<Void> write = Sinks.empty()
            writes << write
            write.asMono()
        }
        handler.onOpen(session, Mock(HttpRequest))
        handler.onMessage('{"type":"connection_init"}', session)
        [handler, session]
    }
}
