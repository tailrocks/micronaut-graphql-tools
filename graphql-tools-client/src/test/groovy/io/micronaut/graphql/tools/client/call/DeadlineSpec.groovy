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
package io.micronaut.graphql.tools.client.call

import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.PropertySource
import io.micronaut.core.annotation.AnnotationMetadata
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.GraphQLClientAttributes
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLRequest
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.declarative.TimeoutClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.client.HttpClientRegistry
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import jakarta.inject.Inject
import jakarta.inject.Singleton
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.function.Consumer

/**
 * A deadline ends one call on its own, whatever the read timeout of the transport is: the call fails as a timeout, and the HTTP
 * exchange is cancelled, which the server sees as a closed connection. Every case runs on the Netty and on the JDK transport.
 */
class DeadlineSpec extends Specification {

    @Singleton
    static class HoldClient {
        @Inject
        @GraphQLClient(id = 'hold', endpoint = '/hold')
        GraphQLHttpClient client
    }

    @Shared @AutoCleanup EmbeddedServer nettyServing = serve(false)
    @Shared @AutoCleanup EmbeddedServer jdkServing = serve(true)
    @Shared Set<String> warm = [] as Set
    @Shared Map<String, ApplicationContext> contexts = [netty: nettyServing.applicationContext, jdk: jdkServing.applicationContext]

    private static EmbeddedServer serve(boolean jdk) {
        EmbeddedServer serving = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1] + (jdk ? ['test.jdk-transport': true] : [:]))
        serving.applicationContext.environment.addPropertySource(PropertySource.of(['micronaut.http.services.hold.url': "http://localhost:${serving.port}"]))
        serving
    }

    private static GraphQLRequest.Builder<Map<String, Object>> held() {
        GraphQLRequest.builder().document('{ a }')
    }

    private GraphQLHttpClient clientFor(String transportName, URI endpoint) {
        def transport = contexts[transportName].getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA)
        GraphQLHttpClient.builder().endpoint(endpoint).httpClient(transport).objectMapper(contexts[transportName].getBean(ObjectMapper)).build()
    }

    private GraphQLHttpClient client(String transport) {
        contexts[transport].getBean(HoldClient).client
    }

    /**
     * The server of a transport, holding the next requests. The first call of a transport connects and loads classes, which can take longer
     * than a short deadline, so each transport is warmed up once.
     */
    private HoldController hold(String transport) {
        def server = contexts[transport].getBean(HoldController)
        if (warm.add(transport)) {
            server.reset()
            server.release()
            client(transport).executeBlocking(held().build())
            contexts[transport].getBean(TimeoutClient).unbounded()
        }
        server.reset()
        server
    }

    void "a call that is still running at its deadline fails as a timeout, on the #transport transport"() {
        given:
        def server = hold(transport)

        when:
        long start = System.nanoTime()
        Throwable failure = null
        try {
            client(transport).executeBlocking(held().timeout(Duration.ofSeconds(1)).build())
        } catch (Throwable thrown) {
            failure = thrown
        }
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        def e = failure
        e instanceof GraphQLTransportException
        e.timeout
        e.code == 'transport-timeout'
        e.status == GraphQLTransportException.NO_STATUS
        e.message.contains('PT1S')
        e.cause instanceof TimeoutException
        server.awaitArrivals(1, 10)

        and: 'the deadline, not the default read timeout of the transport (10 seconds), ended the call'
        elapsed >= 900
        elapsed < 5_000

        cleanup:
        server.release()

        where:
        transport << ['netty', 'jdk']
    }

    void "the deadline cancels the exchange: the client closes the connection that the request is on, on the #transportName transport"() {
        given:
        def raw = new SilentServer()
        def transport = contexts[transportName].getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA)
        def silent = GraphQLHttpClient.builder().endpoint(raw.endpoint()).httpClient(transport)
                .objectMapper(contexts[transportName].getBean(ObjectMapper)).build()

        when:
        def future = silent.executeAsync(held().timeout(Duration.ofMillis(300)).build())

        then: 'the request reaches the server, which holds it open'
        raw.arrived.get(10, TimeUnit.SECONDS)
        !raw.closed.isDone()

        when:
        future.get(10, TimeUnit.SECONDS)

        then:
        def failure = thrown(ExecutionException)
        failure.cause.timeout

        and: 'the server sees the connection close at once, long before the 10 seconds of the default read timeout could close it'
        raw.closed.get(3, TimeUnit.SECONDS)

        cleanup:
        silent?.close()
        raw?.close()

        where:
        transportName << ['netty', 'jdk']
    }

    void "the deadline bounds the whole call: a response that trickles in within the read timeout is cut off, on the #transportName transport"() {
        given:
        def trickle = new TrickleServer(150)
        def trickling = clientFor(transportName, trickle.endpoint())
        def control = new TrickleServer(150)
        def uncut = clientFor(transportName, control.endpoint())

        when: 'without a deadline the transport waits, because every byte comes within its read timeout'
        long begin = System.nanoTime()
        def whole = uncut.executeBlocking(held().build())
        long uncutMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin)

        then:
        whole.dataOrThrow() == [a: 1]
        uncutMillis >= 2000

        when: 'with a deadline the same server is cut off long before it has finished'
        long start = System.nanoTime()
        Throwable failure = null
        try {
            trickling.executeBlocking(held().timeout(Duration.ofMillis(700)).build())
        } catch (Throwable thrown) {
            failure = thrown
        }
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        failure instanceof GraphQLTransportException
        failure.timeout
        elapsed >= 600
        elapsed < 1800

        cleanup:
        trickling?.close()
        uncut?.close()
        trickle?.close()
        control?.close()

        where:
        transportName << ['netty', 'jdk']
    }

    void "the deadline covers the connection: a handshake that never finishes ends at the deadline, on the #transportName transport"() {
        given: 'a server that accepts the connection and never answers the TLS handshake'
        def raw = new SilentServer()
        def silent = clientFor(transportName, raw.endpoint('https'))

        when:
        long start = System.nanoTime()
        Throwable failure = null
        try {
            silent.executeBlocking(held().timeout(Duration.ofMillis(500)).build())
        } catch (Throwable thrown) {
            failure = thrown
        }
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        raw.arrived.get(10, TimeUnit.SECONDS)
        failure instanceof GraphQLTransportException
        failure.timeout
        elapsed >= 400
        elapsed < 5_000

        and: 'the JDK transport abandons the handshake at once; the Netty transport leaves the half-open connection to its own handshake timeout'
        transportName == 'netty' || raw.closed.get(3, TimeUnit.SECONDS)

        cleanup:
        silent?.close()
        raw?.close()

        where:
        transportName << ['netty', 'jdk']
    }

    void "a call on the same client succeeds after another one timed out, on the #transport transport"() {
        given:
        def server = hold(transport)

        when:
        client(transport).executeBlocking(held().timeout(Duration.ofMillis(300)).build())

        then:
        thrown(GraphQLTransportException)

        when:
        server.release()
        def next = client(transport).executeBlocking(held().timeout(Duration.ofSeconds(30)).build())

        then:
        next.dataOrThrow() == [a: 1]

        when: 'and the same through a declarative client of the same service'
        def declared = contexts[transport].getBean(TimeoutClient).generous()

        then:
        declared == [a: 1]

        where:
        transport << ['netty', 'jdk']
    }

    void "a continuation of a timed-out call runs on a thread of its own, not on the timer"() {
        given:
        def server = hold('netty')
        def ran = new CompletableFuture<String>()

        when:
        client('netty').executeAsync(held().timeout(Duration.ofMillis(200)).build()).whenComplete { value, error ->
            ran.complete(Thread.currentThread().name)
        }

        then:
        ran.get(10, TimeUnit.SECONDS).startsWith('graphql-client-deadline-')

        cleanup:
        server.release()
    }

    void "a continuation that blocks does not delay the deadline of another call"() {
        given:
        def server = hold('netty')
        def blocked = new CountDownLatch(1)
        def inside = new CompletableFuture<Boolean>()

        when: 'the continuation of a call that timed out blocks its thread'
        client('netty').executeAsync(held().timeout(Duration.ofMillis(200)).build()).whenComplete { value, error ->
            inside.complete(true)
            blocked.await(30, TimeUnit.SECONDS)
        }
        assert inside.get(10, TimeUnit.SECONDS)

        and: 'another call has a deadline in the meantime'
        long start = System.nanoTime()
        Throwable other = null
        try {
            client('netty').executeBlocking(held().timeout(Duration.ofMillis(300)).build())
        } catch (Throwable caught) {
            other = caught
        }
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        then:
        other instanceof GraphQLTransportException
        other.timeout
        elapsed < 3_000

        cleanup:
        blocked.countDown()
        server.release()
    }

    void "a continuation that makes a blocking call with a deadline of its own does not deadlock"() {
        given:
        def server = hold('netty')
        def nested = new CompletableFuture<Throwable>()

        when:
        client('netty').executeAsync(held().timeout(Duration.ofMillis(200)).build()).exceptionally { error ->
            try {
                client('netty').executeBlocking(held().timeout(Duration.ofMillis(200)).build())
                nested.complete(null)
            } catch (Throwable caught) {
                nested.complete(caught)
            }
            null
        }

        then:
        def inner = nested.get(10, TimeUnit.SECONDS)
        inner instanceof GraphQLTransportException
        inner.timeout

        cleanup:
        server.release()
    }

    void "blocking calls that occupy every thread of the common pool still end at their deadline"() {
        given:
        def server = hold('netty')
        int threads = Math.max(2, ForkJoinPool.commonPool().parallelism)

        when:
        def calls = (1..threads).collect {
            CompletableFuture.supplyAsync {
                try {
                    client('netty').executeBlocking(held().timeout(Duration.ofMillis(300)).build())
                    'completed'
                } catch (GraphQLTransportException e) {
                    e.timeout ? 'timeout' : 'failed'
                }
            }
        }

        then:
        calls.collect { it.get(8, TimeUnit.SECONDS) } == ['timeout'] * threads

        cleanup:
        server.release()
    }

    /**
     * A server that answers a request with a chunked response whose body comes one byte at a time, a pause apart.
     */
    static class TrickleServer implements Closeable {

        final ServerSocket socket = new ServerSocket(0, 50, InetAddress.loopbackAddress)
        private final Thread thread

        TrickleServer(long pauseMillis) {
            thread = Thread.start {
                try {
                    socket.accept().withCloseable { connection ->
                        connection.inputStream.read(new byte[4096])
                        def out = connection.outputStream
                        out.write('HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\n\r\n'.bytes)
                        out.flush()
                        '{"data":{"a":1}}'.each { character ->
                            Thread.sleep(pauseMillis)
                            out.write("1\r\n${character}\r\n".bytes)
                            out.flush()
                        }
                        out.write('0\r\n\r\n'.bytes)
                        out.flush()
                    }
                } catch (IOException | InterruptedException ignored) {
                    // the client gave up: that is what the test shows
                }
            }
        }

        URI endpoint() {
            URI.create("http://127.0.0.1:${socket.localPort}/graphql")
        }

        @Override
        void close() {
            socket.close()
            thread.interrupt()
            thread.join(5000)
        }
    }

    /**
     * A server that reads a request and never answers, and tells when the peer closes the connection.
     */
    static class SilentServer implements Closeable {

        final ServerSocket socket = new ServerSocket(0, 50, InetAddress.loopbackAddress)
        final CompletableFuture<Boolean> arrived = new CompletableFuture<>()
        final CompletableFuture<Boolean> closed = new CompletableFuture<>()
        private final Thread thread = Thread.start {
            try {
                socket.accept().withCloseable { connection ->
                    def input = connection.inputStream
                    byte[] buffer = new byte[4096]
                    int read
                    while ((read = input.read(buffer)) != -1) {
                        arrived.complete(true)
                    }
                    closed.complete(true)
                }
            } catch (IOException ignored) {
                closed.complete(true)
            }
        }

        URI endpoint(String scheme = 'http') {
            URI.create("${scheme}://127.0.0.1:${socket.localPort}/graphql")
        }

        @Override
        void close() {
            socket.close()
            thread.join(5000)
        }
    }

    void "a call that finishes before its deadline is not affected, on the #transport transport"() {
        given:
        def server = hold(transport)
        server.release()

        when:
        def response = client(transport).executeBlocking(held().timeout(Duration.ofSeconds(30)).build())

        then:
        response.dataOrThrow() == [a: 1]

        when: 'the deadline of a call that finished is long over'
        def other = client(transport).executeBlocking(held().timeout(Duration.ofMillis(300)).build())
        Thread.sleep(1000)

        then:
        other.dataOrThrow() == [a: 1]
        noExceptionThrown()

        where:
        transport << ['netty', 'jdk']
    }

    void "a call without a deadline is bounded by the transport alone"() {
        given:
        def server = hold('netty')

        when:
        def future = client('netty').executeAsync(held().build())
        assert server.awaitArrivals(1, 10)
        Thread.sleep(400)

        then:
        !future.done

        cleanup:
        server.release()
        future.get(10, TimeUnit.SECONDS)
    }

    void "the reactive variant fails with the timeout, and a late response changes nothing"() {
        given:
        def server = hold('netty')
        def signals = new CopyOnWriteArrayList<Object>()
        def failed = new CompletableFuture<Boolean>()
        Flux.from(client('netty').execute(held().timeout(Duration.ofMillis(300)).build())).subscribe(
                { signals << it }, { signals << it; failed.complete(true) }, { signals << 'complete' })

        when: 'the call times out, and then the server answers'
        assert failed.get(10, TimeUnit.SECONDS)
        server.release()
        Thread.sleep(500)

        then: 'the subscriber got the timeout and nothing else'
        signals.size() == 1
        signals[0] instanceof GraphQLTransportException
        signals[0].timeout
    }

    void "the future of a call that timed out stays failed when the server answers late"() {
        given:
        def server = hold('netty')
        def future = client('netty').executeAsync(held().timeout(Duration.ofMillis(300)).build())
        def failure = future.handle { value, error -> error }.get(10, TimeUnit.SECONDS)

        when:
        server.release()
        Thread.sleep(500)

        then:
        failure instanceof GraphQLTransportException
        failure.timeout
        future.isCompletedExceptionally()
        future.handle { value, error -> error }.get(1, TimeUnit.SECONDS).is(failure)
    }

    void "the future variant fails with the timeout"() {
        given:
        def server = hold('netty')

        when:
        client('netty').executeAsync(held().timeout(Duration.ofMillis(200)).build()).get(10, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause instanceof GraphQLTransportException
        e.cause.timeout

        cleanup:
        server.release()
    }

    void "the attribute of the customizer sets the deadline of a call and replaces the timeout of the request"() {
        given:
        def server = hold(transport)
        Consumer shorter = { it.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofMillis(200)) } as Consumer

        when:
        client(transport).executeBlocking(held().timeout(Duration.ofSeconds(30)).build(), shorter)

        then:
        def e = thrown(GraphQLTransportException)
        e.timeout

        cleanup:
        server.release()

        where:
        transport << ['netty', 'jdk']
    }

    void "the attribute bounds the call of a descriptor and the call of a session"() {
        given:
        def server = hold('netty')
        Consumer bound = { it.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofMillis(200)) } as Consumer
        def descriptor = [
                getName      : { 'Held' },
                getKind      : { OperationType.QUERY },
                getDocument  : { '{ a }' },
                getHash      : { 'x' },
                getVariables : { [:] },
                getResultType: { Argument.mapOf(String, Object) },
                getRootField : { null },
        ] as OperationDescriptor

        when:
        client('netty').executeBlocking(descriptor, bound)

        then:
        def first = thrown(GraphQLTransportException)
        first.timeout

        when:
        client('netty').newSession().executeBlocking(held().build(), bound)

        then:
        def second = thrown(GraphQLTransportException)
        second.timeout

        cleanup:
        server.release()
    }

    void "a deadline that is not positive is rejected"() {
        when:
        held().timeout(timeout)

        then:
        thrown(IllegalArgumentException)

        where:
        timeout << [Duration.ZERO, Duration.ofSeconds(-1)]
    }

    void "a request without a timeout reads back null, and the builder takes null as none"() {
        expect:
        held().build().timeout == null
        held().timeout(Duration.ofSeconds(5)).timeout(null).build().timeout == null
        held().timeout(Duration.ofSeconds(5)).build().timeout == Duration.ofSeconds(5)
    }

    private static final class EventObserver implements GraphQLClientObserver {

        final List<String> events = new CopyOnWriteArrayList<>()

        @Override
        Object start(String operationName, OperationType operationType) {
            events << 'start'
            new Object()
        }

        @Override
        void end(Object token, String operationName, OperationType operationType, GraphQLClientOutcome outcome) {
            events << 'end'
        }
    }

    /** A client from the builder, whose client-wide customizer sets the deadline attribute to the given value. */
    private GraphQLHttpClient.Managed clientWith(String transportName, Object clientWide, GraphQLClientObserver observer = null) {
        def transport = contexts[transportName].getBean(HttpClientRegistry).getClient(AnnotationMetadata.EMPTY_METADATA)
        def serving = transportName == 'jdk' ? jdkServing : nettyServing
        def builder = GraphQLHttpClient.builder().endpoint(URI.create("http://localhost:${serving.port}/hold")).httpClient(transport)
                .objectMapper(contexts[transportName].getBean(ObjectMapper))
                .requestCustomizer({ MutableHttpRequest<?> http -> http.setAttribute(GraphQLClientAttributes.TIMEOUT, clientWide) } as Consumer<MutableHttpRequest<?>>)
        if (observer != null) {
            builder.observer(observer)
        }
        builder.build()
    }

    void "a client-wide attribute is the default deadline of a call without any other, on the #transport transport"() {
        given:
        def server = hold(transport)
        def client = clientWith(transport, Duration.ofMillis(200))

        when:
        client.executeBlocking(held().build())

        then:
        def e = thrown(GraphQLTransportException)
        e.timeout

        cleanup:
        server.release()
        client?.close()

        where:
        transport << ['netty', 'jdk']
    }

    void "the attribute of the call replaces the client-wide one, whichever is shorter, on the #transport transport"() {
        given:
        def server = hold(transport)
        def longDefault = clientWith(transport, Duration.ofSeconds(30))
        def shortDefault = clientWith(transport, Duration.ofMillis(200))
        Consumer shorter = { it.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofMillis(200)) } as Consumer
        Consumer longer = { it.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ofSeconds(30)) } as Consumer

        when: 'a shorter deadline of the call ends it long before the client-wide one'
        longDefault.executeBlocking(held().build(), shorter)

        then:
        thrown(GraphQLTransportException)

        when: 'a longer deadline of the call outlasts the client-wide one'
        def future = shortDefault.executeAsync(held().build(), longer)
        Thread.sleep(700)

        then:
        !future.done

        when:
        server.release()

        then:
        future.get(10, TimeUnit.SECONDS).dataOrThrow() != null

        cleanup:
        server.release()
        longDefault?.close()
        shortDefault?.close()

        where:
        transport << ['netty', 'jdk']
    }

    void "the timeout of a request beats the client-wide attribute, on the #transport transport"() {
        given:
        def server = hold(transport)
        def shortDefault = clientWith(transport, Duration.ofMillis(200))
        def longDefault = clientWith(transport, Duration.ofSeconds(30))

        when: 'a request that states a longer deadline is not cut off by the shorter default of the client'
        def future = shortDefault.executeAsync(held().timeout(Duration.ofSeconds(30)).build())
        Thread.sleep(700)

        then:
        !future.done

        when:
        server.release()

        then:
        future.get(10, TimeUnit.SECONDS).dataOrThrow() != null

        when: 'a request that states a shorter deadline is cut off before the longer default of the client'
        server.reset()
        long start = System.nanoTime()
        longDefault.executeBlocking(held().timeout(Duration.ofMillis(200)).build())

        then:
        def e = thrown(GraphQLTransportException)
        e.timeout
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 5_000

        cleanup:
        server.release()
        shortDefault?.close()
        longDefault?.close()

        where:
        transport << ['netty', 'jdk']
    }

    void "a client-wide attribute that is not a positive Duration fails the call as a failed future, with no observer start or end"() {
        given:
        def observer = new EventObserver()
        def client = clientWith('netty', value, observer)

        when:
        client.executeAsync(held().build()).get(5, TimeUnit.SECONDS)

        then:
        def e = thrown(ExecutionException)
        e.cause instanceof IllegalArgumentException
        observer.events.empty

        cleanup:
        client?.close()

        where:
        value << ['5s', Duration.ZERO, Duration.ofSeconds(-1)]
    }

    void "a non-positive attribute fails the call"() {
        given:
        Consumer invalid = { it.setAttribute(GraphQLClientAttributes.TIMEOUT, Duration.ZERO) } as Consumer

        when:
        client('netty').executeBlocking(held().build(), invalid)

        then:
        thrown(IllegalArgumentException)
    }

    void "a declarative operation with a timeout fails as a timeout in each return shape, on the #transport transport"() {
        given:
        def server = hold(transport)
        def timeouts = contexts[transport].getBean(TimeoutClient)

        when:
        timeouts.blocking()

        then:
        def blocking = thrown(GraphQLTransportException)
        blocking.timeout
        blocking.code == 'transport-timeout'

        when:
        timeouts.future().get(10, TimeUnit.SECONDS)

        then:
        def future = thrown(ExecutionException)
        future.cause instanceof GraphQLTransportException
        future.cause.timeout

        when:
        Mono.from(timeouts.publisher()).block(Duration.ofSeconds(10))

        then:
        def publisher = thrown(GraphQLTransportException)
        publisher.timeout

        cleanup:
        server.release()

        where:
        transport << ['netty', 'jdk']
    }

    void "a declarative timeout reads an ISO duration and a property placeholder"() {
        given:
        def server = hold('netty')
        def timeouts = contexts['netty'].getBean(TimeoutClient)

        when:
        timeouts.isoDuration()

        then:
        thrown(GraphQLTransportException)

        when:
        timeouts.placeholder()

        then:
        thrown(GraphQLTransportException)

        cleanup:
        server.release()
    }

    void "a declarative operation whose deadline is longer than its call, and one without a timeout, are not affected"() {
        given:
        def server = hold('netty')
        server.release()
        def timeouts = contexts['netty'].getBean(TimeoutClient)

        expect:
        timeouts.generous() == [a: 1]
        timeouts.unbounded() == [a: 1]
    }

    void "a declarative timeout that cannot be used fails the first call with its reason"() {
        given:
        def timeouts = contexts['netty'].getBean(TimeoutClient)

        when:
        timeouts."$method"()

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.UNSUPPORTED_SIGNATURE
        e.message.contains("TimeoutClient#$method")
        e.message.contains(reason)

        where:
        method        | reason
        'notADuration' | 'is not a duration'
        'negative'     | 'must be positive'
        'subscription' | 'subscription, which has no deadline'
    }
}
