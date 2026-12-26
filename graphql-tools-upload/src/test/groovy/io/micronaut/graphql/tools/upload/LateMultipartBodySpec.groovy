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
package io.micronaut.graphql.tools.upload

import graphql.ExecutionInput
import graphql.schema.DataFetchingEnvironment
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Primary
import io.micronaut.context.annotation.Requires
import io.micronaut.context.propagation.slf4j.MdcPropagationContext
import io.micronaut.core.propagation.MutablePropagatedContext
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.annotation.RequestFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.http.multipart.CompletedFileUpload
import io.micronaut.http.netty.channel.EventLoopGroupRegistry
import io.micronaut.json.JsonMapper
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import org.slf4j.MDC
import reactor.core.publisher.Mono
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * A request whose body arrives after its headers: the operation runs in the propagated context of the request, with what a
 * server filter has put there. The client writes to a socket, so that the file is sent only when the server has the headers.
 */
class LateMultipartBodySpec extends Specification {

    static final String SPEC_NAME = 'LateMultipartBodySpec'
    static final String BOUNDARY = 'late-body-boundary'
    static final String MARK = 'X-Mark'

    static final Semaphore ARRIVED = new Semaphore(0)
    static final Set<Thread> FILTER_THREADS = ConcurrentHashMap.newKeySet()

    @Language('GraphQL')
    static final String SCHEMA = '''
scalar Upload

schema { query: Query mutation: Mutation }

type Query { here: String! }

type Mutation {
  seen(file: Upload!): Seen!
  later(file: Upload!): Seen!
}

type Seen {
  atSubscribe: String!
  resolver: String!
  child: String!
}
'''

    static final String QUERY = 'mutation ($file: Upload!) { seen(file: $file) { atSubscribe resolver child } later(file: $file) { resolver child } }'

    ApplicationContext context
    EmbeddedServer server
    JsonMapper json

    private void start(String executor, Map<String, Object> config = [:]) {
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse(SCHEMA))
        context = ApplicationContext.builder(
                ['spec.name'                                 : SPEC_NAME,
                 'micronaut.server.host'                     : '127.0.0.1',
                 'micronaut.server.port'                     : -1,
                 'graphql.graphql-ws.enabled'                : false,
                 'graphql.graphiql.enabled'                  : false,
                 'micronaut.graphql.tools.execution.executor': executor] + config, 'test')
                .singletons(registry)
                .start()
        server = context.getBean(EmbeddedServer).start()
        json = context.getBean(JsonMapper)
        ARRIVED.drainPermits()
        FILTER_THREADS.clear()
    }

    void cleanup() {
        context?.close()
    }

    void "the operation runs in the context of the request, the file #arrival (executor #executor)"() {
        given:
        start(executor)

        when:
        List<String> outcomes = (1..50).collect { number ->
            String id = "request-$number"
            def data = json.readValue(upload(late, [(MARK): id]).body, Map).data
            [data.seen.atSubscribe, data.seen.resolver, data.seen.child, data.later.resolver, data.later.child]
                    .collect { it == "$id|$id".toString() ? 'kept' : it }.join(' ')
        }

        then:
        outcomes.countBy { it } == ['kept kept kept kept kept': 50]

        where:
        executor   | late
        'blocking' | true
        'none'     | true
        'blocking' | false
        'none'     | false

        arrival = late ? 'after the headers' : 'with the headers'
    }

    void "a request to which the filters add nothing runs as before, and the network threads keep nothing (executor #executor)"() {
        given:
        start(executor)

        when:
        upload(true, [(MARK): 'first'])
        def data = json.readValue(upload(true, [:]).body, Map).data
        List<String> leftovers = onNetworkThreads {
            "${PropagatedContext.find().present} ${MDC.get('mark')}".toString()
        }

        then:
        [data.seen.atSubscribe, data.seen.resolver, data.seen.child, data.later.resolver, data.later.child].every { it == 'none|null' }
        leftovers.every { it == 'false null' }

        where:
        executor << ['blocking', 'none']
    }

    void "a request that is refused after its late body is answered with #status, and the network threads keep nothing"() {
        given:
        start('blocking')

        when:
        def reply = send(true, [(MARK): 'refused', 'Content-Type': "multipart/form-data; boundary=$BOUNDARY"] + headers,
                part('operations', JsonOf.write([query: '{ here }'])), part('map', map) + end())
        List<String> leftovers = onNetworkThreads {
            "${PropagatedContext.find().present} ${MDC.get('mark')}".toString()
        }

        then:
        reply.status == status
        reply.body.contains(fragment)
        leftovers.every { it == 'false null' }

        where:
        status | headers                | map                        | fragment
        400    | [:]                    | '{"0":["variables.file"]}' | GraphQLUpload.INVALID_REQUEST_CODE
        406    | [Accept: 'text/html']  | '{}'                       | ''
    }

    private List<String> onNetworkThreads(Callable<String> probe) {
        Set<Thread> visited = []
        List<String> results = []
        context.getBean(EventLoopGroupRegistry).defaultEventLoopGroup.each { loop ->
            results << loop.submit({
                visited << Thread.currentThread()
                probe.call()
            } as Callable<String>).get(20, TimeUnit.SECONDS)
        }
        assert !FILTER_THREADS.empty && visited.containsAll(FILTER_THREADS)
        results
    }

    private Reply upload(boolean late, Map<String, String> headers) {
        String first = part('operations', JsonOf.write([query: QUERY, variables: [file: null]])) + part('map', '{"0":["variables.file"]}')
        String rest = part('0', 'content', '; filename="f.txt"') + end()
        Reply reply = send(late, headers + ['Content-Type': "multipart/form-data; boundary=$BOUNDARY".toString()], first, rest)
        assert reply.status == 200
        assert !reply.body.contains('"errors"')
        reply
    }

    private static String part(String name, String content, String filename = '') {
        "--$BOUNDARY\r\nContent-Disposition: form-data; name=\"$name\"$filename\r\nContent-Type: text/plain\r\n\r\n$content\r\n"
    }

    private static String end() {
        "--$BOUNDARY--\r\n"
    }

    /** Sends a POST in one write, or, when late, sends the rest of the body only after the server has the request. */
    private Reply send(boolean late, Map<?, ?> headers, String first, String rest) {
        byte[] start = first.getBytes(StandardCharsets.UTF_8)
        byte[] remaining = rest.getBytes(StandardCharsets.UTF_8)
        String head = "POST /graphql HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\nContent-Length: ${start.length + remaining.length}\r\n" +
                headers.collect { name, value -> "$name: $value\r\n" }.join('') + '\r\n'
        new Socket('127.0.0.1', server.port).withCloseable { socket ->
            socket.soTimeout = 20_000
            def out = new BufferedOutputStream(socket.outputStream, 65536)
            out.write(head.getBytes(StandardCharsets.US_ASCII))
            out.write(start)
            if (late) {
                out.flush()
                assert ARRIVED.tryAcquire(20, TimeUnit.SECONDS)
            }
            out.write(remaining)
            out.flush()
            String response = new String(socket.inputStream.readAllBytes(), StandardCharsets.UTF_8)
            if (!late) {
                assert ARRIVED.tryAcquire(20, TimeUnit.SECONDS)
            }
            new Reply(status: response.split(' ', 3)[1] as int, body: response.substring(response.indexOf('\r\n\r\n') + 4))
        }
    }

    static String here() {
        "${PropagatedContext.getOrEmpty().find(Mark).map { it.id }.orElse('none')}|${MDC.get('mark')}"
    }

    static class Reply {
        int status
        String body
    }

    static class Mark implements PropagatedContextElement {
        String id
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @ServerFilter('/graphql')
    static class Marking {
        @RequestFilter
        void mark(HttpRequest<?> request, MutablePropagatedContext propagated) {
            String id = request.headers.get(MARK)
            if (id != null) {
                propagated.add(new Mark(id: id))
                propagated.add(new MdcPropagationContext([mark: id]))
            }
            FILTER_THREADS << Thread.currentThread()
            ARRIVED.release()
        }
    }

    /** Reads the context when the input is subscribed, which the library does on the thread that starts the operation. */
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @Primary
    static class Noting implements GraphQLExecutionInputCustomizer {
        @Override
        Publisher<ExecutionInput> customize(ExecutionInput input, HttpRequest request, MutableHttpResponse<String> response) {
            Mono.fromSupplier {
                input.graphQLContext.put('atSubscribe', here())
                input
            }
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Singleton
    @GraphQLRootResolver
    static class Resolvers {

        String here() { LateMultipartBodySpec.here() }

        Seen seen(CompletedFileUpload file, DataFetchingEnvironment environment) {
            new Seen(atSubscribe: environment.graphQlContext.get('atSubscribe'), resolver: LateMultipartBodySpec.here())
        }

        /** The stage completes on a thread of the application, so its child field runs where the library restores the context. */
        CompletableFuture<Seen> later(CompletedFileUpload file) {
            String resolver = LateMultipartBodySpec.here()
            CompletableFuture.supplyAsync({ new Seen(atSubscribe: '', resolver: resolver) },
                    CompletableFuture.delayedExecutor(2, TimeUnit.MILLISECONDS))
        }

    }

    @GraphQLType
    static class Seen {
        String atSubscribe
        String resolver

        String getChild() { LateMultipartBodySpec.here() }
    }

    static class JsonOf {
        static String write(Object value) {
            groovy.json.JsonOutput.toJson(value)
        }
    }

}
