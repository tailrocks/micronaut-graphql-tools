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
package io.micronaut.graphql.tools.client.testing

import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpExchange
import spock.lang.AutoCleanup
import spock.lang.Specification

import java.net.ConnectException
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

import static io.micronaut.graphql.tools.client.testing.RequestMatcher.operation

/** The server can misbehave on request (drop a connection, cut a body short, answer late) and has a clear lifecycle. */
class StubServerFailureModesSpec extends Specification {

    @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    void "disconnect closes the connection before any byte, and the request is still recorded"() {
        given:
        server.replyWith(Reply.disconnect())

        when:
        Wire.post(server.endpoint)

        then:
        thrown(IOException)
        server.requests.size() == 1
    }

    void "truncated declares the whole body and sends half, so the client sees an early end"() {
        given:
        server.replyWith(Reply.truncated(Reply.json('{"data":{"order":{"id":"1"}}}')))

        when:
        Wire.post(server.endpoint)

        then:
        thrown(IOException)
        server.requests.size() == 1
    }

    void "a reply that fails after the headers went out sends no second status and closes the exchange"() {
        given:
        def exchange = Mock(HttpExchange)

        when:
        GraphQLStubServer.writeReply(exchange, Reply.data('{}'))

        then:
        notThrown(Throwable)
        _ * exchange.responseHeaders >> new Headers()
        1 * exchange.sendResponseHeaders(200, _)
        1 * exchange.responseBody >> { throw new IllegalStateException('the body stream broke') }
        _ * exchange.responseCode >> 200
        0 * exchange.sendResponseHeaders(500, _)
        1 * exchange.close()
    }

    // The constructors of a reply refuse a header name that is not a token and a CR or LF, but not every value the JDK cannot write (see the
    // real-socket case below), so this case makes the exchange fail to cover the 500 path itself.
    void "a reply that fails before the headers went out is answered 500 with the cause on the same exchange"() {
        given:
        def exchange = Mock(HttpExchange)
        def headers = new Headers()
        def written = new ByteArrayOutputStream()
        def status = []

        when:
        GraphQLStubServer.writeReply(exchange, Reply.data('{}'))

        then:
        notThrown(Throwable)
        _ * exchange.responseHeaders >> { throw new IllegalStateException('the headers broke') } >> headers
        _ * exchange.responseCode >> -1
        1 * exchange.sendResponseHeaders(500, _) >> { status << it[0] }
        1 * exchange.responseBody >> written
        status == [500]
        written.toString('UTF-8').startsWith('the reply could not be written: java.lang.IllegalStateException: the headers broke')
        headers.getFirst('Content-Type') == 'text/plain; charset=utf-8'
        headers.size() == 1
    }

    void "a header value that the JDK cannot write is answered 500 with the cause, over a real socket, and is recorded"() {
        given:
        server.replyWith(Reply.status(200).withHeader('X-V', 'caf\u00e9 \u4e2d'))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == 500
        answer.header('content-type') == 'text/plain; charset=utf-8'
        answer.body.startsWith('the reply could not be written')
        answer.header('x-v') == null
        server.requests.size() == 1
    }

    void "truncated refuses a body that cannot be cut"() {
        when:
        Reply.truncated(Reply.status(200))

        then:
        thrown(IllegalArgumentException)
    }

    void "delayed answers after the pause, and after() is the fluent form"() {
        given:
        server.on(operation('Slow')).thenReply(Reply.delayed(Duration.ofMillis(400), Reply.data('{"slow":true}')))
        server.on(operation('Slower')).thenReply(Reply.data('{"slower":true}').after(Duration.ofMillis(400)))

        when:
        def started = System.nanoTime()
        def slow = Wire.post(server.endpoint, '{"operationName":"Slow"}')
        def slowMillis = (System.nanoTime() - started) / 1_000_000
        started = System.nanoTime()
        def slower = Wire.post(server.endpoint, '{"operationName":"Slower"}')
        def slowerMillis = (System.nanoTime() - started) / 1_000_000

        then:
        slow.body == '{"data":{"slow":true}}'
        slower.body == '{"data":{"slower":true}}'
        slowMillis >= 350
        slowerMillis >= 350
    }

    void "a reply later than the client's read timeout is a timeout"() {
        given:
        server.replyWith(Reply.data('{}').after(Duration.ofSeconds(3)))

        when:
        Wire.send('POST', server.endpoint, '{}', [:], Duration.ofMillis(200))

        then:
        thrown(HttpTimeoutException)
        server.requests.size() == 1
    }

    void "stop refuses the next connection and keeps the recorded requests"() {
        given:
        server.replyWith(Reply.data('{}'))
        Wire.post(server.endpoint)

        when:
        server.stop()
        Wire.post(server.endpoint)

        then:
        thrown(ConnectException)
        server.requests.size() == 1
        server.getOnlyRequest().path == '/graphql'
        server.port > 0
    }

    void "stop twice and close after stop do nothing"() {
        when:
        server.stop()
        server.stop()
        server.close()
        server.close()

        then:
        noExceptionThrown()
    }

    void "close is idempotent, frees the port and ends the handler threads"() {
        given:
        def handler = new AtomicReference<Thread>()
        server.replyWith(Reply.data('{}'))
        server.on(RequestMatcher.any()).thenAnswer { request -> handler.set(Thread.currentThread()); Reply.data('{}') }
        Wire.post(server.endpoint)
        def port = server.port

        when:
        server.close()
        server.close()

        then:
        noExceptionThrown()
        handler.get() != null
        handler.get().join(5000)
        !handler.get().alive
        new ServerSocket(port, 1, InetAddress.getLoopbackAddress()).close()

        when:
        Wire.post(URI.create("http://127.0.0.1:$port/graphql"))

        then:
        thrown(ConnectException)
    }

    void "start with a null default reply fails before the server starts, so no dispatcher thread is left running"() {
        given: 'a started server adds one dispatcher thread, so the count below sees a leaked one'
        int before = dispatchers()
        GraphQLStubServer probe = GraphQLStubServer.start('/graphql')
        assert dispatchers() == before + 1
        probe.close()
        assert dispatchers() == before

        when:
        GraphQLStubServer.start('/graphql', null)

        then:
        NullPointerException e = thrown()
        e.message == 'reply'
        dispatchers() == before
    }

    void "close interrupts a reply function that is blocked"() {
        given:
        def interrupted = new AtomicBoolean()
        def entered = new CountDownLatch(1)
        server.replyWith(Reply.data('{}'))
        server.on(RequestMatcher.any()).thenAnswer { request ->
            entered.countDown()
            try {
                new CountDownLatch(1).await()
            } catch (InterruptedException e) {
                interrupted.set(true)
                throw e
            }
            Reply.data('{}')
        }
        def pending = Wire.sendAsync('POST', server.endpoint)
        assert entered.await(10, TimeUnit.SECONDS)

        when:
        server.close()

        then:
        interrupted.get() || waitFor { interrupted.get() }
        when:
        pending.get(10, TimeUnit.SECONDS)

        then:
        thrown(ExecutionException)
    }

    void "reset interrupts a blocked reply function, waits for it, and the cut-off client gets no reply"() {
        given:
        def interrupted = new AtomicBoolean()
        def entered = new CountDownLatch(1)
        server.on(RequestMatcher.any()).thenAnswer { request ->
            entered.countDown()
            try {
                new CountDownLatch(1).await()
            } catch (InterruptedException e) {
                interrupted.set(true)
                throw e
            }
            Reply.data('{"from":"test A"}')
        }
        def pending = Wire.sendAsync('POST', server.endpoint)
        assert entered.await(10, TimeUnit.SECONDS)

        when:
        server.reset()

        then: "reset has waited for the function: the flag is set when it returns"
        interrupted.get()

        when:
        pending.get(10, TimeUnit.SECONDS)

        then:
        thrown(ExecutionException)
    }

    void "a late reply of a function that ignores the interrupt cannot reach the next test"() {
        given:
        def entered = new CountDownLatch(1)
        server.on(RequestMatcher.any()).thenAnswer { request ->
            entered.countDown()
            def end = System.nanoTime() + 700_000_000L
            while (System.nanoTime() < end) {
                try { Thread.sleep(50) } catch (InterruptedException ignored) { }
            }
            Reply.data('{"from":"test A"}')
        }
        def pending = Wire.sendAsync('POST', server.endpoint)
        assert entered.await(10, TimeUnit.SECONDS)

        when:
        server.reset()
        server.replyWith(Reply.data('{"from":"test B"}'))
        def next = Wire.post(server.endpoint)

        then:
        next.body == '{"data":{"from":"test B"}}'

        when:
        def late = pending.handle { answer, error -> answer?.body }.get(10, TimeUnit.SECONDS)

        then:
        late == null
        server.requests.size() == 1
    }

    void "reset keeps the port and the server keeps answering"() {
        given:
        def port = server.port

        when:
        server.reset()
        server.replyWith(Reply.data('{"again":true}'))

        then:
        server.port == port
        Wire.post(server.endpoint).body == '{"data":{"again":true}}'
    }

    void "a reply function that calls reset on its own server does not wait for itself, and its own reply is dropped"() {
        given:
        server.on(RequestMatcher.any()).thenAnswer { request -> server.reset(); Reply.data('{}') }

        when:
        def started = System.nanoTime()
        Wire.post(server.endpoint)

        then:
        thrown(IOException)
        (System.nanoTime() - started) / 1_000_000 < 4000
    }

    private static int dispatchers() {
        Thread.getAllStackTraces().keySet().count { Thread t -> t.alive && t.name == 'HTTP-Dispatcher' } as int
    }

    private static boolean waitFor(Closure<Boolean> condition) {
        def end = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < end) {
            if (condition()) {
                return true
            }
            Thread.sleep(20)
        }
        false
    }
}
