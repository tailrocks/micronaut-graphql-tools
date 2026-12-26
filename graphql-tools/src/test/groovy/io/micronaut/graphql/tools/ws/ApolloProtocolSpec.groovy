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
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.GraphQLJsonSerializer
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsConfiguration
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse
import io.micronaut.context.BeanContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.websocket.GraphQLConnectionInterceptor
import io.micronaut.graphql.tools.websocket.GraphQLConnectionResult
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
import spock.lang.Specification

import java.time.Duration
import java.lang.ref.WeakReference
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The messages of the deprecated Apollo {@code graphql-ws} sub-protocol, as {@code micronaut-graphql} 4 sent them. */
class ApolloProtocolSpec extends Specification {

    private static final String START = '{"id":"7","type":"start","payload":{"query":"{ hello }"}}'

    List<Map> sent = []
    Closure<Publisher<ExecutionResult>> execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build()) }
    List<CloseReason> closed = []
    List<GraphQLConnectionInterceptor> interceptors = []
    boolean keepAlive = true
    boolean sendFails = false
    /** The initialisation timeouts that the handler scheduled: the delay, the task and whether it was cancelled. */
    List<Map> timers = []
    /** Runs while a session closes, after the close is recorded: what another thread does in the gap of a close. */
    Closure<?> whileClosing = null
    /** When set, answers a write with the publisher of the write, given the message as JSON text. */
    Closure<Publisher<?>> writes = null
    List<WeakReference<Map>> parsedRefs = []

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

    def "without an interceptor a start before connection_init runs as it always did"() {
        when:
        def (handler, session) = connect()
        handler.onMessage(START, session)

        then:
        sent*.type == ['data', 'complete']
        closed.isEmpty()
    }

    def "with an interceptor a start before connection_init is refused with connection_error and the close code 4401"() {
        given:
        interceptors = [{ GraphQLConnectionResult.accept() } as GraphQLConnectionInterceptor]

        when:
        def (handler, session) = connect()
        handler.onMessage(START, session)

        then:
        sent*.type == ['connection_error']
        closed*.code == [4401]
    }

    def "a second connection_init closes the connection with 4429 and asks the interceptors once"() {
        given:
        def calls = new AtomicInteger()
        interceptors = [{ calls.incrementAndGet(); GraphQLConnectionResult.accept() } as GraphQLConnectionInterceptor]

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        calls.get() == 1
        sent*.type == ['connection_ack', 'ka']
        closed*.code == [4429]
    }

    def "without an interceptor a repeated connection_init is acknowledged again"() {
        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        sent*.type == ['connection_ack', 'ka', 'connection_ack', 'ka']
        closed.isEmpty()
    }

    def "a rejection answers connection_error, closes with its code and drops the messages that were waiting for it"() {
        given:
        interceptors = [{ GraphQLConnectionResult.reject(4403, 'Forbidden') } as GraphQLConnectionInterceptor]

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init","payload":{"token":"wrong"}}', session)
        handler.onMessage(START, session)
        handler.onMessage('{"id":"7","type":"stop"}', session)

        then:
        sent*.type == ['connection_error']
        sent[0].payload == [message: 'Forbidden']
        closed*.code == [4403]
        closed*.reason == ['Forbidden']
    }

    def "a client that closes while the interceptor decides gets nothing, and the waiting messages are dropped"() {
        given:
        def entered = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()

        when: 'the interceptor is still deciding when the next message and the close arrive'
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        handler.onMessage(START, session)
        handler.onClose(session)
        release.countDown()
        init.join(10_000)

        then:
        !init.alive
        sent.isEmpty()
        closed.isEmpty()
    }

    def "a client that sends more messages than the limit while the interceptor decides is closed with 4429, and the messages are released"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        parsedRefs.clear()

        when: 'the messages up to the limit wait'
        (1..64).each { handler.onMessage(startOf(it), session) }

        then:
        closed.isEmpty()

        when: 'one more does not'
        handler.onMessage(startOf(65), session)

        then:
        closed*.code == [4429]
        closed*.reason == ['Too many messages before the connection was accepted.']

        and: 'the waiting messages are released while the interceptor is still deciding'
        liveParsed() == 0

        when: 'the interceptor answers late and the connection is closed by now'
        release.countDown()
        init.join(10_000)

        then:
        !init.alive
        sent.isEmpty()
        closed*.code == [4429]
    }

    def "a client that floods a hung interceptor keeps at most the limit of messages in memory"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        parsedRefs.clear()

        when:
        (1..1000).each { handler.onMessage(startOf(it), session) }

        then:
        parsedRefs.size() == 1000
        liveParsed() <= 64

        cleanup:
        release.countDown()
        init.join(10_000)
    }

    def "a close while the interceptor decides releases the waiting messages at once, with the interceptor still hung"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        parsedRefs.clear()
        (1..10).each { handler.onMessage(startOf(it), session) }

        when:
        handler.onClose(session)

        then:
        liveParsed() == 0

        when:
        release.countDown()
        init.join(10_000)

        then:
        !init.alive
        sent.isEmpty()
        closed.isEmpty()
    }

    def "a close while an accepted decision runs the messages before it releases none of the messages after it"() {
        given: 'an interceptor that accepts only when released, and a first start that stops inside its execution'
        def (decided, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        def (running, proceed) = [new CountDownLatch(1), new CountDownLatch(1)]
        def executed = new AtomicInteger()
        execution = {
            executed.incrementAndGet()
            running.countDown()
            proceed.await(10, TimeUnit.SECONDS)
            Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build())
        }
        interceptors = [{
            decided.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        decided.await(10, TimeUnit.SECONDS)
        (1..5).each { handler.onMessage(startOf(it), session) }

        when: 'the decision is accepted, so the first start runs on the thread of the interceptor and holds the rest of the chain behind it'
        release.countDown()
        running.await(10, TimeUnit.SECONDS)

        and: 'the connection closes while that start runs, after the decision has been made and before the other four ran'
        handler.onClose(session)
        proceed.countDown()
        init.join(10_000)

        then: 'only the start that began before the close was executed'
        !init.alive
        executed.get() == 1
    }

    def "a start that waited for the decision is answered only after connection_ack is written"() {
        given: 'connection_ack stays unwritten until the test lets it go, as when the decision is made off the thread that reads the connection'
        keepAlive = false
        def ackWritten = new CompletableFuture<Void>()
        def written = Collections.synchronizedList([])
        writes = { String text ->
            String type = new JsonSlurper().parseText(text).type
            Mono.defer {
                written << type
                type == 'connection_ack' ? Mono.fromFuture(ackWritten) : Mono.empty()
            }
        }
        interceptors = [{ GraphQLConnectionResult.accept() } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()

        when:
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage(startOf(1), session)

        then: 'the start waits for the write of connection_ack'
        written == ['connection_ack']

        when:
        ackWritten.complete(null)

        then:
        written == ['connection_ack', 'data', 'complete']
        closed.isEmpty()
    }

    def "a connection_ack that cannot be written closes the connection with 1011 and drops the messages that waited for it"() {
        given:
        keepAlive = false
        def written = Collections.synchronizedList([])
        writes = { String text ->
            String type = new JsonSlurper().parseText(text).type
            Mono.defer {
                written << type
                type == 'connection_ack' ? Mono.error(new IllegalStateException('the socket is gone')) : Mono.empty()
            }
        }
        interceptors = [{ GraphQLConnectionResult.accept() } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()

        when:
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage(startOf(1), session)

        then:
        written == ['connection_ack']
        closed*.code == [1011]
    }

    def "every message up to the limit that waited for an accepting interceptor runs, in order"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        (1..64).each { handler.onMessage(startOf(it), session) }

        when:
        release.countDown()
        init.join(10_000)

        then:
        sent*.type.take(2) == ['connection_ack', 'ka']
        sent.findAll { it.type == 'data' }*.id == (1..64)*.toString()
        closed.isEmpty()
    }

    private static String startOf(int id) {
        '{"id":"' + id + '","type":"start","payload":{"query":"{ hello }"}}'
    }

    /** How many of the parsed messages are still reachable after a garbage collection, which is as long as something holds them. */
    private int liveParsed() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (true) {
            System.gc()
            int live = parsedRefs.count { it.get() != null }
            if (live == 0 || System.nanoTime() > deadline) {
                return live
            }
            Thread.sleep(50)
        }
    }

    def "a failure while the decision is answered closes the connection with 1011 and drops the waiting messages"() {
        given:
        sendFails = true
        def (handler, session) = connect()

        when:
        handler.onMessage('{"type":"connection_init"}', session)
        sendFails = false
        handler.onMessage(START, session)

        then:
        !('data' in sent*.type)
        closed*.code == [1011]
    }

    def "a mutation is refused with an error message that has the id of the operation, and is not executed"() {
        given:
        def queries = []
        execution = { queries << 'ran'; Mono.just(ExecutionResultImpl.newExecutionResult().data([status: 'mutation m1']).build()) }

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage(start, session)

        then:
        queries.isEmpty()
        sent*.type == ['error']
        sent*.id == ['9']
        sent[0].payload.errors*.message == [message]
        sent[0].payload.errors*.extensions == [[code: 'METHOD_NOT_ALLOWED']]
        closed.isEmpty()

        where:
        start                                                                                                      | message
        '{"id":"9","type":"start","payload":{"query":"mutation { status(id: \\"m1\\") }"}}'                    | 'A mutation cannot be executed over the Apollo protocol. Send it with POST.'
        '{"id":"9","type":"start","payload":{"query":"mutation Save { status(id: \\"m1\\") }"}}'               | "The mutation 'Save' cannot be executed over the Apollo protocol. Send it with POST."
        '{"id":"9","type":"start","payload":{"query":"query Q { hello } mutation Save { status(id: \\"m1\\") }","operationName":"Save"}}' | "The mutation 'Save' cannot be executed over the Apollo protocol. Send it with POST."
    }

    def "a query of a document that also has a mutation is executed when the query is the selected operation"() {
        given:
        def queries = []
        execution = { queries << 'ran'; Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build()) }

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()
        handler.onMessage('{"id":"9","type":"start","payload":{"query":"query Q { hello } mutation Save { status(id: \\"m1\\") }","operationName":"Q"}}', session)

        then:
        queries == ['ran']
        sent*.type == ['data', 'complete']
    }

    def "an exception thrown synchronously while a message is handled is answered with connection_error and the connection stays open"() {
        given:
        execution = { throw new IllegalStateException('boom') }
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()

        when:
        handler.onMessage(START, session)

        then:
        sent*.type == ['connection_error']
        closed.isEmpty()

        when: 'the operation id is free again and the next message of the connection is handled'
        execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build()) }
        sent.clear()
        handler.onMessage(START, session)

        then:
        sent*.type == ['data', 'complete']
        closed.isEmpty()
    }

    def "an Error thrown while a message is handled closes the connection with 1011 and the messages after it are skipped"() {
        given:
        execution = { throw new AssertionError('boom') }
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        sent.clear()

        when:
        handler.onMessage(START, session)
        execution = { Mono.just(ExecutionResultImpl.newExecutionResult().data([hello: 'world']).build()) }
        handler.onMessage('{"id":"8","type":"start","payload":{"query":"{ hello }"}}', session)

        then:
        closed*.code == [1011]
        sent.isEmpty()
    }

    def "an Error thrown by an interceptor closes the connection with 1011 and drops the waiting messages"() {
        given:
        interceptors = [{ throw new AssertionError('boom') } as GraphQLConnectionInterceptor]

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage(START, session)

        then:
        sent.isEmpty()
        closed*.code == [1011]
    }

    def "a VirtualMachineError of an interceptor closes the connection with 1011, drops the waiting messages and is not swallowed"() {
        given:
        interceptors = [{ throw new OutOfMemoryError('boom') } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()

        when:
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        thrown(OutOfMemoryError)
        closed*.code == [1011]
        sent.isEmpty()

        when: 'a message that was waiting for the decision arrives afterwards'
        handler.onMessage(START, session)

        then:
        sent.isEmpty()
    }

    def "a connection that sends no connection_init is closed with 4408 and the reason of graphql-transport-ws after the configured wait"() {
        when:
        def (handler, session) = connect()

        then: 'one timer, of the same setting as graphql-transport-ws'
        timers*.delay == [Duration.ofSeconds(5)]

        when:
        timers[0].task.run()

        then:
        closed*.code == [4408]
        closed*.reason == ['Connection initialisation timeout.']
        sent.isEmpty()
    }

    def "a connection whose decision never completes is closed with 4408 when the wait passes"() {
        given:
        def entered = new CountDownLatch(1)
        def release = new CountDownLatch(1)
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()

        when: 'the interceptor never returns, so there is no decision'
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        handler.onMessage(START, session)
        timers[0].task.run()

        then:
        closed*.code == [4408]
        closed*.reason == ['Connection initialisation timeout.']

        when: 'the connection is gone and the interceptor returns late: nothing is answered'
        handler.onClose(session)
        release.countDown()
        init.join(10_000)

        then:
        !init.alive
        sent.isEmpty()
        closed.size() == 1
    }

    def "the timeout while messages wait for the decision closes with 4408 once, and the close releases the waiting messages"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        parsedRefs.clear()
        (1..10).each { handler.onMessage(startOf(it), session) }

        when: 'the wait passes with the messages below the limit still waiting'
        fire(timers[0])

        then:
        closed*.code == [4408]

        when: 'the server reports the close, as it does for every close of a session'
        handler.onClose(session)

        then: 'the waiting messages are released with the interceptor still hung'
        liveParsed() == 0

        when: 'the interceptor answers late'
        release.countDown()
        init.join(10_000)
        fire(timers[0])

        then: 'nothing runs and the connection is not closed a second time'
        !init.alive
        sent.isEmpty()
        closed*.code == [4408]
    }

    def "an interceptor that accepts after the 4408 timeout fired runs none of the waiting messages, with no report of the close"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        (1..10).each { handler.onMessage(startOf(it), session) }

        when: 'the wait passes, and the interceptor accepts before the server reports the close'
        fire(timers[0])
        release.countDown()
        init.join(10_000)

        then: 'no message of the closed connection runs and nothing is acknowledged'
        !init.alive
        sent.isEmpty()
        closed*.code == [4408]
    }

    def "the overflow close with 4429 cancels the timer, so the wait does not close the connection a second time"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)

        when:
        (1..65).each { handler.onMessage(startOf(it), session) }
        fire(timers[0])

        then:
        timers[0].cancelled
        closed*.code == [4429]

        cleanup:
        release.countDown()
        init.join(10_000)
    }

    def "the timer that fires while the overflow closes the session cannot close it a second time"() {
        given:
        def (entered, release) = [new CountDownLatch(1), new CountDownLatch(1)]
        interceptors = [{
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
            GraphQLConnectionResult.accept()
        } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()
        def init = Thread.start { handler.onMessage('{"type":"connection_init"}', session) }
        entered.await(10, TimeUnit.SECONDS)
        (1..64).each { handler.onMessage(startOf(it), session) }
        whileClosing = { CloseReason reason -> if (reason.code == 4429) { timers[0].task.run() } }

        when: 'the wait passes in the very moment the session is being closed for the overflow'
        handler.onMessage(startOf(65), session)

        then:
        closed*.code == [4429]

        cleanup:
        release.countDown()
        init.join(10_000)
    }

    def "the decision cancels the timer, so a connection that was accepted or rejected is not closed with 4408"() {
        given:
        interceptors = [{ result } as GraphQLConnectionInterceptor]
        def (handler, session) = connect()

        when:
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        timers[0].cancelled
        !(4408 in closed*.code)

        where:
        result << [GraphQLConnectionResult.accept(), GraphQLConnectionResult.reject(4403, 'Forbidden')]
    }

    def "without an interceptor connection_init cancels the timer"() {
        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init"}', session)

        then:
        timers[0].cancelled
        closed.isEmpty()
    }

    def "connection_terminate does not end the wait: a client that terminates and then idles is closed with 4408"() {
        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_terminate"}', session)

        then:
        !timers[0].cancelled

        when: 'the client sends nothing more'
        fire(timers[0])

        then:
        closed*.code == [4408]
        closed*.reason == ['Connection initialisation timeout.']
    }

    def "the close of the connection cancels the timer"() {
        when:
        def (handler, session) = connect()
        handler.onClose(session)

        then:
        timers[0].cancelled
    }

    def "without an interceptor the first valid start cancels the timer, so a client that never sends connection_init keeps working"() {
        when:
        def (handler, session) = connect()
        handler.onMessage(START, session)

        then:
        timers[0].cancelled
        sent*.type == ['data', 'complete']

        when: 'the wait passes'
        fire(timers[0])
        handler.onMessage(START, session)

        then:
        closed.isEmpty()
        sent*.type == ['data', 'complete', 'data', 'complete']
    }

    def "without an interceptor a start that is not valid or a message that is not a start leaves the timer running, so the wait still ends with 4408"() {
        when:
        def (handler, session) = connect()
        handler.onMessage(message, session)

        then:
        !timers[0].cancelled

        when: 'the wait passes'
        fire(timers[0])

        then:
        closed*.code == [4408]
        closed*.reason == ['Connection initialisation timeout.']

        where:
        message << ['{"type":"start","payload":{"query":""}}', '{"type":"start"}', '{"id":"7","type":"start","payload":{"query":""}}',
                    '{"type":"nope"}', 'not json']
    }

    def "with an interceptor a start before connection_init is refused with 4401 and leaves the timer running"() {
        given:
        interceptors = [{ GraphQLConnectionResult.accept() } as GraphQLConnectionInterceptor]

        when:
        def (handler, session) = connect()
        handler.onMessage(START, session)

        then:
        closed*.code == [4401]
        !timers[0].cancelled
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

    def "the JSON value null is answered with connection_error, and the connection goes on"() {
        when:
        def (handler, session) = connect()
        handler.onMessage('null', session)

        then:
        sent*.type == ['connection_error']
        closed.isEmpty()

        when:
        sent.clear()
        handler.onMessage(START, session)

        then:
        sent*.type == ['data', 'complete']
    }

    def "a message that does not parse is logged by its length, not by its text"() {
        given:
        Logger logger = (Logger) LoggerFactory.getLogger(LibraryGraphQLApolloWsHandler)
        def log = new ListAppender<ILoggingEvent>()
        log.start()
        logger.addAppender(log)

        when:
        def (handler, session) = connect()
        handler.onMessage('{"type":"connection_init","payload":{"name":"the-text-of-a-client"}', session)

        then:
        sent*.type == ['connection_error']
        log.list*.formattedMessage.any { it.contains('characters') }
        !log.list*.formattedMessage.any { it.contains('the-text-of-a-client') }

        cleanup:
        logger.detachAppender(log)
    }

    /** What a scheduler does when the delay passes: it runs the task, unless the timer was cancelled. */
    private static void fire(Map timer) {
        if (!timer.cancelled) {
            timer.task.run()
        }
    }

    private List connect() {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> Map parsed = new JsonSlurper().parseText(text); parsedRefs << new WeakReference<Map>(parsed); parsed }
        GraphQLJsonSerializer serializer = Mock(GraphQLJsonSerializer)
        serializer.serialize(_) >> { args ->
            GraphQLApolloWsResponse response = args[0]
            Map message = [type: response.type]
            if (response.id != null) {
                message.id = response.id
            }
            if (response.payload != null) {
                message.payload = response.payload.specification
            }
            sent << (new JsonSlurper().parseText(JsonOutput.toJson(message)) as Map)
            JsonOutput.toJson(message)
        }
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                execution()
            }
        }
        GraphQLApolloWsConfiguration configuration = new GraphQLApolloWsConfiguration()
        configuration.keepAliveEnabled = keepAlive
        GraphQLToolsConfiguration toolsConfiguration = new GraphQLToolsConfiguration()
        toolsConfiguration.execution.executor = 'none'
        GraphQLWsConfiguration wsConfiguration = new GraphQLWsConfiguration()
        wsConfiguration.connectionInitWaitTimeout = Duration.ofSeconds(5)
        TaskScheduler scheduler = Mock(TaskScheduler)
        scheduler.schedule(_ as Duration, _ as Runnable) >> { Duration delay, Runnable task ->
            Map timer = [delay: delay, task: task, cancelled: false]
            ScheduledFuture future = Mock(ScheduledFuture)
            future.cancel(_) >> { timer.cancelled = true; true }
            timers << timer
            future
        }
        def handler = new LibraryGraphQLApolloWsHandler(invocation, json, serializer, configuration, wsConfiguration, scheduler,
                interceptors, toolsConfiguration, Mock(ExecutorSelector), Mock(BeanContext))
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.send(_) >> { args -> if (sendFails) { throw new IllegalStateException('the socket is gone') }; writes != null ? writes(args[0] as String) : Mono.empty() }
        session.close(_) >> { CloseReason reason -> closed << reason; whileClosing?.call(reason); null }
        handler.onOpen(session, Mock(HttpRequest))
        [handler, session]
    }
}
