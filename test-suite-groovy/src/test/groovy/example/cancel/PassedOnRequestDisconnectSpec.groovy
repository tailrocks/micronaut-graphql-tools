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
package example.cancel

import example.tck.DisconnectCounters
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.version.VersionUtils
import io.micronaut.graphql.tools.tck.Tck
import io.micronaut.http.HttpRequest
import reactor.core.publisher.Flux
import io.micronaut.http.server.annotation.PreMatching
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Controller
import io.micronaut.http.HttpResponse
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.http.HttpRequestWrapper
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.annotation.Filter
import io.micronaut.http.filter.HttpServerFilter
import io.micronaut.http.filter.ServerFilterChain
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** A filter of the application may hand on another request object than the server made. A client that leaves is noticed then too. */
class PassedOnRequestDisconnectSpec extends Specification {

    static final String PASSED_ON = 'request.passed-on'

    /** Core 5.2 does not give the body of a request to a route behind a filter that passes on a wrapper; core 5.3 does. */
    static final boolean WRAPPER_KEEPS_THE_BODY = VersionUtils.isAtLeastMicronautVersion('5.3.0')

    static final List<String> WRAPPED = WRAPPER_KEEPS_THE_BODY ? ['wrapped'] : []

    /** Turns on an executor of one thread, so that an operation waits in its queue while that thread is busy. */
    static final String ONE_THREAD = 'executor.one-thread'

    void "a client that leaves while its operation waits for the executor is noticed: #kind request"() {
        given:
        ApplicationContext context = queueing(kind)
        EmbeddedServer server = context.getBean(EmbeddedServer).start()
        DisconnectCounters counters = context.getBean(DisconnectCounters)
        OneThread executor = context.getBean(OneThread)
        CountDownLatch busy = new CountDownLatch(1)
        executor.pool.execute { busy.await(10, TimeUnit.SECONDS) }

        when: 'the client leaves before its operation starts'
        new Socket(server.host, server.port).withCloseable { Socket socket ->
            send(socket, server)
            new PollingConditions(timeout: 10).eventually { assert executor.pool.queue.size() == 1 }
        }
        // the server has to see the closed connection before the operation starts
        Thread.sleep(500)
        busy.countDown()
        // the field completes 500 ms after it started, and a child that must not run would run then
        executor.pool.submit { }.get(10, TimeUnit.SECONDS)
        Thread.sleep(1500)

        then:
        counters.starts.get() == 0
        counters.childRuns.get() == 0

        cleanup:
        busy?.countDown()
        context?.close()

        where:
        kind << ['unchanged', 'mutated', 'replaced-body'] + WRAPPED
    }

    void "a client that waits for an operation in the queue of the executor gets its answer: #kind request"() {
        given:
        ApplicationContext context = queueing(kind)
        EmbeddedServer server = context.getBean(EmbeddedServer).start()
        OneThread executor = context.getBean(OneThread)
        CountDownLatch busy = new CountDownLatch(1)
        executor.pool.execute { busy.await(10, TimeUnit.SECONDS) }

        when:
        String response = new Socket(server.host, server.port).withCloseable { Socket socket ->
            socket.soTimeout = 10_000
            send(socket, server)
            new PollingConditions(timeout: 10).eventually { assert executor.pool.queue.size() == 1 }
            busy.countDown()
            socket.inputStream.getText('UTF-8')
        }

        then:
        response.contains('{"data":{"slowParent":{"child":"ran"}}}')

        cleanup:
        busy?.countDown()
        context?.close()

        where:
        kind << ['unchanged', 'mutated', 'replaced-body'] + WRAPPED
    }

    void "what a client gets behind a filter that passes on a wrapper of the request"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
                .properties(Tck.applicationProperties('disconnect') + [(PASSED_ON): 'wrapped'])
                .start()
        EmbeddedServer server = context.getBean(EmbeddedServer).start()

        when:
        String response = new Socket(server.host, server.port).withCloseable { Socket socket ->
            socket.soTimeout = 10_000
            send(socket, server)
            socket.inputStream.getText('UTF-8')
        }

        then:
        if (WRAPPER_KEEPS_THE_BODY) {
            assert response.contains('{"data":{"slowParent":{"child":"ran"}}}')
        } else {
            assert response.startsWith('HTTP/1.1 400')
            assert context.getBean(DisconnectCounters).starts.get() == 0
        }

        cleanup:
        context?.close()
    }

    /** A route of the application that runs the operation itself, through {@code GraphQLInvocation}. */
    static final String OWN_ROUTE = 'route.own'

    void "a client that leaves is noticed: #filter filter, graphql.path #graphqlPath, POST #requestPath"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
                .properties(Tck.applicationProperties('disconnect')
                        + [(PASSED_ON): filter, 'graphql.path': graphqlPath, (OWN_ROUTE): 'true'])
                .start()
        EmbeddedServer server = context.getBean(EmbeddedServer).start()
        DisconnectCounters counters = context.getBean(DisconnectCounters)
        byte[] body = '{"query":"{ slowParent { child } }"}'.getBytes(StandardCharsets.UTF_8)

        when: 'the client leaves while the first field is pending'
        new Socket(server.host, server.port).withCloseable { Socket socket ->
            socket.outputStream << ("POST $requestPath HTTP/1.1\r\nHost: ${server.host}\r\nContent-Type: application/json\r\n" +
                    "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n").toString().getBytes(StandardCharsets.US_ASCII)
            socket.outputStream << body
            socket.outputStream.flush()
            new PollingConditions(timeout: 10).eventually { assert counters.starts.get() == 1 }
        }
        Thread.sleep(1500)

        then:
        context.getBean(PassedOnCount).count.get() == 1
        counters.childRuns.get() == 0

        cleanup:
        context?.close()

        where:
        filter          | graphqlPath | requestPath
        'pre-matching'  | '/graphql'  | '/graphql'
        'every-path'    | 'gql'       | '/gql'
        'every-path'    | '/gql/'     | '/gql'
        'every-path'    | '/graphql'  | '/own'
        'pre-matching'  | '/graphql'  | '/own'
    }

    private static ApplicationContext queueing(String kind) {
        ApplicationContext.builder()
                .properties(Tck.applicationProperties('disconnect')
                        + [(PASSED_ON): kind, (ONE_THREAD): 'true', 'micronaut.graphql.tools.execution.executor': 'one-thread'])
                .start()
    }

    private static void send(Socket socket, EmbeddedServer server) {
        byte[] body = '{"query":"{ slowParent { child } }"}'.getBytes(StandardCharsets.UTF_8)
        socket.outputStream << ("POST /graphql HTTP/1.1\r\nHost: ${server.host}\r\nContent-Type: application/json\r\n" +
                "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n").toString().getBytes(StandardCharsets.US_ASCII)
        socket.outputStream << body
        socket.outputStream.flush()
    }

    void "a client that leaves is noticed when a filter passes on a #kind request"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
                .properties(Tck.applicationProperties('disconnect') + [(PASSED_ON): kind])
                .start()
        EmbeddedServer server = context.getBean(EmbeddedServer).start()
        DisconnectCounters counters = context.getBean(DisconnectCounters)
        byte[] body = '{"query":"{ slowParent { child } }"}'.getBytes(StandardCharsets.UTF_8)

        when: 'the client leaves while the first field is pending'
        new Socket(server.host, server.port).withCloseable { Socket socket ->
            socket.outputStream << ("POST /graphql HTTP/1.1\r\nHost: ${server.host}\r\nContent-Type: application/json\r\n" +
                    "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n").toString().getBytes(StandardCharsets.US_ASCII)
            socket.outputStream << body
            socket.outputStream.flush()
            new PollingConditions(timeout: 10).eventually { assert counters.starts.get() == 1 }
        }
        // the field completes 500 ms after it started: wait well past that for a child that must not run
        Thread.sleep(1500)

        then:
        context.getBean(PassedOn).count.get() == 1
        counters.childRuns.get() == 0

        cleanup:
        context?.close()

        where:
        kind << ['mutated', 'replaced-body'] + WRAPPED
    }
}

class PassedOn implements HttpServerFilter {

    final java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger()
    private final Closure<HttpRequest<?>> passOn

    PassedOn(Closure<HttpRequest<?>> passOn) {
        this.passOn = passOn
    }

    @Override
    Publisher<MutableHttpResponse<?>> doFilter(HttpRequest<?> request, ServerFilterChain chain) {
        count.incrementAndGet()
        chain.proceed(passOn.call(request))
    }
}

@Filter('/graphql')
@Requires(property = PassedOnRequestDisconnectSpec.PASSED_ON, value = 'mutated')
class MutatingRequestFilter extends PassedOn {
    MutatingRequestFilter() {
        super({ HttpRequest<?> request -> request.mutate().header('X-Id', '1') })
    }
}

@Filter('/graphql')
@Requires(property = PassedOnRequestDisconnectSpec.PASSED_ON, value = 'replaced-body')
class ReplacingBodyFilter extends PassedOn {
    ReplacingBodyFilter() {
        super({ HttpRequest<?> request -> request.mutate().body('{"query":"{ slowParent { child } }"}') })
    }
}

@Filter('/graphql')
@Requires(property = PassedOnRequestDisconnectSpec.PASSED_ON, value = 'wrapped')
class WrappingRequestFilter extends PassedOn {
    WrappingRequestFilter() {
        super({ HttpRequest<?> request -> new HttpRequestWrapper<>(request) })
    }
}

/** Counts the requests that a filter passed on. */
class PassedOnCount {
    final java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger()
}

@ServerFilter('/**')
@Requires(property = PassedOnRequestDisconnectSpec.PASSED_ON, value = 'pre-matching')
class PreMatchingMutatingFilter extends PassedOnCount {
    @RequestFilter
    @PreMatching
    HttpRequest<?> passOn(HttpRequest<?> request) {
        count.incrementAndGet()
        request.mutate().header('X-Id', '1')
    }
}

@ServerFilter('/**')
@Requires(property = PassedOnRequestDisconnectSpec.PASSED_ON, value = 'every-path')
class EveryPathMutatingFilter extends PassedOnCount {
    @RequestFilter
    HttpRequest<?> passOn(HttpRequest<?> request) {
        count.incrementAndGet()
        request.mutate().header('X-Id', '1')
    }
}

@Controller('/own')
@Requires(property = PassedOnRequestDisconnectSpec.OWN_ROUTE, value = 'true')
class OwnGraphQLController {

    private final GraphQLInvocation invocation

    OwnGraphQLController(GraphQLInvocation invocation) {
        this.invocation = invocation
    }

    @Post(produces = 'application/json')
    Publisher<String> run(HttpRequest<String> request) {
        def data = new GraphQLInvocationData('{ slowParent { child } }', null, null)
        Flux.from(invocation.invoke(data, request, HttpResponse.ok())).map { String.valueOf(it.toSpecification()) }
    }
}

/** The executor of the operations in the queued cases; its queue tells the test that the request has arrived there. */
class OneThread {
    final ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>())
}

@Factory
@Requires(property = PassedOnRequestDisconnectSpec.ONE_THREAD, value = 'true')
class OneThreadExecutor {

    @Singleton
    OneThread oneThread() {
        new OneThread()
    }

    @Singleton
    @Named('one-thread')
    ExecutorService oneThreadExecutor(OneThread oneThread) {
        oneThread.pool
    }
}
