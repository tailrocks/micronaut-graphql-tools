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

import ch.qos.logback.classic.Level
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
import io.micronaut.context.ApplicationContext
import io.micronaut.context.BeanContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.json.JsonMapper
import io.micronaut.scheduling.ScheduledExecutorTaskScheduler
import io.micronaut.scheduling.TaskScheduler
import io.micronaut.scheduling.executor.ExecutorSelector
import io.micronaut.websocket.CloseReason
import io.micronaut.websocket.WebSocketSession
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Specification
import org.slf4j.LoggerFactory
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture

/**
 * The server sends {@code ping} itself when {@code micronaut.graphql.tools.graphql-ws.ping-interval} is set, and closes a
 * connection that stays silent for {@code pong-timeout} after one. The handler runs on a real scheduler with short
 * durations and the session is a recording double, so every wait is a bounded poll on what the client has received.
 */
class ServerPingSpec extends Specification {

    private static final PollingConditions EVENTUALLY = new PollingConditions(timeout: 5, delay: 0.01)

    @AutoCleanup('shutdownNow')
    ScheduledExecutorService executor = Executors.newScheduledThreadPool(2)

    def "a ping arrives after the acknowledgement and not before it"() {
        given:
        def client = connect(pingMs: 100)

        when: 'the connection is open but sent no connection_init'
        sleepBriefly(400)

        then: 'nothing is sent: the interval starts with the acknowledgement'
        client.types() == []

        when:
        client.send('{"type":"connection_init"}')

        then:
        EVENTUALLY.eventually { assert client.types().take(2) == ['connection_ack', 'ping'] }
        client.closeCodes == []
    }

    def "a client that answers every ping stays open across many intervals"() {
        given:
        def client = connect(pingMs: 50, pongMs: 1000)
        client.send('{"type":"connection_init"}')

        when: 'the client answers ten pings'
        10.times { index ->
            EVENTUALLY.eventually { assert client.count('ping') > index }
            client.send('{"type":"pong"}')
        }

        then:
        client.closeCodes == []
    }

    def "any message of the client counts as a sign of life"() {
        given:
        def client = connect(pingMs: 50, pongMs: 1000)
        client.send('{"type":"connection_init"}')

        when: 'the client sends its own ping instead of a pong, after each ping of the server'
        6.times { index ->
            EVENTUALLY.eventually { assert client.count('ping') > index }
            client.send('{"type":"ping"}')
        }

        then:
        client.closeCodes == []
        client.count('pong') == 6
    }

    def "a client that never answers is closed with 4408 at the first tick after the pong timeout, and is pinged until then"() {
        given:
        def client = connect(pingMs: 50, pongMs: 120)

        when:
        client.send('{"type":"connection_init"}')

        then:
        EVENTUALLY.eventually { assert client.closeCodes == [4408] }
        client.closeReasons == ['Pong timeout.']
        client.count('ping') >= 2
        // the tick judges from the time it recorded, a few microseconds before the double saw the ping
        client.closedAt - client.firstPingAt >= Duration.ofMillis(120 - 25).toNanos()
    }

    def "a pong timeout shorter than the interval closes the connection at a later tick"() {
        given:
        def client = connect(pingMs: 100, pongMs: 30)

        when:
        client.send('{"type":"connection_init"}')

        then:
        EVENTUALLY.eventually { assert client.closeCodes == [4408] }
        client.count('ping') >= 1
        client.closedAt - client.firstPingAt >= Duration.ofMillis(30 - 25).toNanos()
    }

    def "pings come every interval and not every pong timeout, whether or not the client answers"() {
        given: 'a pong timeout of ten seconds, far above the interval'
        def client = connect(pingMs: 50)
        def withinTwoSeconds = new PollingConditions(timeout: 2, delay: 0.01)
        client.send('{"type":"connection_init"}')

        expect: 'ten pings at about 50 ms each'
        withinTwoSeconds.eventually { assert client.count('ping') >= 10 }
        client.closeCodes == []

        when: 'an answering client is pinged as often'
        int before = client.count('ping')
        client.send('{"type":"pong"}')

        then:
        withinTwoSeconds.eventually { assert client.count('ping') >= before + 5 }
        client.closeCodes == []
    }

    def "the connection is closed once, after the first unanswered ping, and the state is released"() {
        given:
        def client = connect(pingMs: 30, pongMs: 30)
        client.send('{"type":"connection_init"}')
        EVENTUALLY.eventually { assert client.closeCodes == [4408] }
        int pings = client.count('ping')

        when:
        sleepBriefly(300)

        then: 'the repeating task is gone: nothing more is sent and no second close happens'
        client.closeCodes == [4408]
        client.count('ping') == pings
        client.attributes.isEmpty()
    }

    def "with the defaults the server never pings and schedules nothing but the initialisation timeout"() {
        given:
        TaskScheduler scheduler = Mock(TaskScheduler)
        def client = connect([:], scheduler)

        when:
        client.send('{"type":"connection_init"}')
        sleepBriefly(300)
        client.send('{"type":"ping"}')
        client.send('{"type":"pong"}')

        then: 'no timer was scheduled after the connection opened, and no ping was written'
        0 * scheduler._
        client.types() == ['connection_ack', 'pong']
    }

    def "a client that closes cancels the timers and nothing is sent to its session afterwards"() {
        given:
        def scheduler = new RecordingScheduler(executor)
        def client = connect([pingMs: 50, pongMs: 5000], scheduler)
        client.send('{"type":"connection_init"}')
        EVENTUALLY.eventually { assert client.count('ping') >= 1 }

        when: 'the client goes away between two pings, and later'
        client.disconnect()
        int sentAtClose = client.sent.size()
        sleepBriefly(400)

        then: 'the timers are cancelled, no frame is written, and the server closes nothing'
        scheduler.futures.every { it.cancelled }
        client.sent.size() == sentAtClose
        client.closeCodes == []
        client.attributes.isEmpty()
    }

    def "a client that closes before the acknowledgement leaves no ping timer"() {
        given:
        def scheduler = new RecordingScheduler(executor)
        def client = connect([pingMs: 50], scheduler)

        when:
        client.disconnect()
        client.send('{"type":"connection_init"}')
        sleepBriefly(300)

        then:
        client.sent.isEmpty()
        scheduler.futures.every { it.cancelled || it.done }
    }

    def "the keys bind from the configuration with their defaults"() {
        given:
        ApplicationContext context = ApplicationContext.builder().properties(properties + ['micronaut.graphql.tools.eager-init': false]).start()

        when:
        def ws = context.getBean(GraphQLToolsConfiguration).graphqlWs

        then:
        ws.pingInterval == interval
        ws.pongTimeout == timeout

        cleanup:
        context.close()

        where:
        properties                                                                                                                     | interval                | timeout
        [:]                                                                                                                            | null                    | Duration.ofSeconds(10)
        ['micronaut.graphql.tools.graphql-ws.ping-interval': '30s', 'micronaut.graphql.tools.graphql-ws.pong-timeout': '5s']          | Duration.ofSeconds(30)  | Duration.ofSeconds(5)
    }

    def "a zero ping interval binds as off: no ping, no timer and no warning"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
                .properties(['micronaut.graphql.tools.graphql-ws.ping-interval': zero, 'micronaut.graphql.tools.eager-init': false]).start()
        def configuration = context.getBean(GraphQLToolsConfiguration)
        configuration.execution.executor = 'none'
        def log = new LogCapture()
        TaskScheduler scheduler = Mock(TaskScheduler)
        def client = connect(configuration, scheduler)

        when:
        client.send('{"type":"connection_init"}')
        sleepBriefly(200)

        then:
        configuration.graphqlWs.pingInterval == bound
        0 * scheduler._
        client.types() == ['connection_ack']
        log.count(Level.WARN) == 0

        cleanup:
        log?.restore()
        context?.close()

        where:
        zero | bound
        '0s' | Duration.ZERO
        // Micronaut's Duration conversion needs a unit: a bare 0 does not convert and leaves the key unset, which is off too
        '0'  | null
    }

    def "a negative interval and a pong timeout that is not positive are rejected"() {
        when:
        new GraphQLToolsConfiguration().graphqlWs."$setter"(Duration.parse(value))

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains(key)

        where:
        setter           | value  | key
        'setPingInterval' | '-PT1S' | 'micronaut.graphql.tools.graphql-ws.ping-interval'
        'setPongTimeout'  | 'PT0S'  | 'micronaut.graphql.tools.graphql-ws.pong-timeout'
        'setPongTimeout'  | '-PT1S' | 'micronaut.graphql.tools.graphql-ws.pong-timeout'
        'setPingInterval' | 'PT0.0005S' | 'micronaut.graphql.tools.graphql-ws.ping-interval'
        'setPingInterval' | 'P2D'   | 'micronaut.graphql.tools.graphql-ws.ping-interval'
        'setPongTimeout'  | 'P2D'   | 'micronaut.graphql.tools.graphql-ws.pong-timeout'
    }

    def "an interval of one millisecond, zero and null are accepted"() {
        when:
        def ws = new GraphQLToolsConfiguration().graphqlWs
        ws.pingInterval = value

        then:
        ws.pingInterval == value

        where:
        value << [Duration.ofMillis(1), Duration.ZERO, Duration.ofDays(1), null]
    }

    def "a scheduler that rejects the ping timer is a warning and the connection works otherwise"() {
        given:
        def log = new LogCapture()
        def scheduler = new ScheduledExecutorTaskScheduler(executor) {
            @Override
            ScheduledFuture<?> scheduleAtFixedRate(Duration initialDelay, Duration period, Runnable task) {
                throw new RejectedExecutionException('shut down')
            }
        }
        def client = connect([pingMs: 50], scheduler)

        when:
        client.send('{"type":"connection_init"}')
        client.send('{"type":"ping"}')

        then: 'one warning, an acknowledged connection that still answers, and nothing closed'
        log.count(Level.WARN) == 1
        client.types() == ['connection_ack', 'pong']
        client.closeCodes == []

        cleanup:
        log?.restore()
    }

    def "a scheduler that rejects the ping timer of a connection that is already gone is quiet"() {
        given:
        def log = new LogCapture()
        def scheduler = new ScheduledExecutorTaskScheduler(executor) {
            @Override
            ScheduledFuture<?> scheduleAtFixedRate(Duration initialDelay, Duration period, Runnable task) {
                throw new RejectedExecutionException('shut down')
            }
        }
        def client = connect([pingMs: 50], scheduler)
        client.open = false

        when: 'the transport closed the socket, and the handler has not seen the close yet'
        client.send('{"type":"connection_init"}')

        then:
        log.count(Level.WARN) == 0
        log.count(Level.DEBUG) >= 1

        cleanup:
        log?.restore()
    }

    def "a tick that fails cancels the timer once, logs once and sends no more"() {
        given:
        def log = new LogCapture()
        def scheduler = new RecordingScheduler(executor)
        def client = connect([pingMs: 30], scheduler)
        client.failPings = true

        when:
        client.send('{"type":"connection_init"}')

        then:
        EVENTUALLY.eventually { assert log.count(Level.WARN) == 1 }
        scheduler.futures.size() == 2 // the initialisation timeout and the ping timer
        scheduler.futures.last().cancelled

        when:
        sleepBriefly(200)

        then: 'the repeating task is gone: no second log, no ping'
        log.count(Level.WARN) == 1
        client.count('ping') == 0
        client.closeCodes == []

        cleanup:
        log?.restore()
    }

    private static void sleepBriefly(long millis) {
        // the only waits of this spec that have no condition to poll: they bound a check that nothing happens
        Thread.sleep(millis)
    }

    private Client connect(Map<String, Integer> ws, TaskScheduler scheduler = new ScheduledExecutorTaskScheduler(executor)) {
        GraphQLToolsConfiguration configuration = new GraphQLToolsConfiguration()
        configuration.execution.executor = 'none'
        if (ws.pingMs) {
            configuration.graphqlWs.pingInterval = Duration.ofMillis(ws.pingMs)
        }
        if (ws.pongMs) {
            configuration.graphqlWs.pongTimeout = Duration.ofMillis(ws.pongMs)
        }
        connect(configuration, scheduler)
    }

    private Client connect(GraphQLToolsConfiguration configuration, TaskScheduler scheduler) {
        JsonMapper json = Mock(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String text, Argument type -> new JsonSlurper().parseText(text) }
        json.writeValueAsString(_) >> { args -> JsonOutput.toJson(args[0]) }
        GraphQLInvocation invocation = new GraphQLInvocation() {
            @Override
            Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
                Mono.just(ExecutionResultImpl.newExecutionResult().build())
            }
        }
        def handler = new LibraryGraphQLWsHandler(invocation, new GraphQLWsConfiguration(), scheduler, json, { Object body -> json.writeValueAsString(body.specification) } as GraphQLJsonSerializer, [], configuration,
                Mock(ExecutorSelector), Mock(BeanContext))
        WebSocketSession session = Mock(WebSocketSession)
        def client = new Client(handler, session)
        session.isOpen() >> { client.open }
        session.put(_, _) >> { args -> client.attributes[args[0].toString()] = args[1]; null }
        session.get(_, _) >> { args -> Optional.ofNullable(client.attributes[args[0].toString()]) }
        session.remove(_) >> { args -> client.attributes.remove(args[0].toString()); null }
        session.send(_) >> { args ->
            if (client.failPings && args[0].toString().contains('"ping"')) {
                throw new IllegalStateException('the socket broke')
            }
            client.record(args[0].toString())
            Mono.empty()
        }
        session.close(_) >> { args ->
            CloseReason reason = args[0]
            client.closedAt = System.nanoTime()
            client.closeCodes << reason.code
            client.closeReasons << reason.reason
            client.disconnect()
            null
        }
        handler.onOpen(session, Mock(HttpRequest))
        client
    }

    /** One connection: what the server wrote to it and how it closed it. */
    private static class Client {
        final LibraryGraphQLWsHandler handler
        final WebSocketSession session
        final Map<String, Object> attributes = [:].asSynchronized()
        final List<String> sent = new CopyOnWriteArrayList<>()
        final List<Integer> closeCodes = new CopyOnWriteArrayList<>()
        final List<String> closeReasons = new CopyOnWriteArrayList<>()
        volatile boolean open = true
        volatile boolean failPings
        volatile long firstPingAt
        volatile long closedAt

        void record(String message) {
            if (firstPingAt == 0 && message.contains('"ping"')) {
                firstPingAt = System.nanoTime()
            }
            sent << message
        }

        Client(LibraryGraphQLWsHandler handler, WebSocketSession session) {
            this.handler = handler
            this.session = session
        }

        void send(String message) {
            handler.onMessage(message, session)
        }

        /** The transport tells the handler that the connection is gone. */
        void disconnect() {
            open = false
            handler.onClose(session)
        }

        List<String> types() {
            sent.collect { new JsonSlurper().parseText(it).type }
        }

        int count(String type) {
            types().count(type)
        }
    }

    /** The events that the handler logs while a test runs, at DEBUG and above. */
    private static class LogCapture {
        final ListAppender<ILoggingEvent> appender = new ListAppender<>()
        final Logger logger = LoggerFactory.getLogger(LibraryGraphQLWsHandler) as Logger
        final Level before = logger.level

        LogCapture() {
            logger.level = Level.DEBUG
            appender.start()
            logger.addAppender(appender)
        }

        int count(Level level) {
            appender.list.count { it.level == level }
        }

        void restore() {
            logger.detachAppender(appender)
            logger.level = before
        }
    }

    /** Remembers every future that the handler obtains, so that a test can see that none is left running. */
    private static class RecordingScheduler extends ScheduledExecutorTaskScheduler {
        final List<ScheduledFuture<?>> futures = new CopyOnWriteArrayList<>()

        RecordingScheduler(ScheduledExecutorService executor) {
            super(executor)
        }

        @Override
        ScheduledFuture<?> schedule(Duration delay, Runnable task) {
            def future = super.schedule(delay, task)
            futures << future
            future
        }

        @Override
        ScheduledFuture<?> scheduleAtFixedRate(Duration initialDelay, Duration period, Runnable task) {
            def future = super.scheduleAtFixedRate(initialDelay, period, task)
            futures << future
            future
        }
    }
}
