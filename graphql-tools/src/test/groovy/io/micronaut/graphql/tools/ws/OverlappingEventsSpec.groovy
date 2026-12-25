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
import io.micronaut.core.annotation.Introspected
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.json.JsonMapper
import io.micronaut.websocket.WebSocketSession
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import spock.lang.Shared

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A field of an event that completes later completes on any thread, and the fields of the events that run side by side
 * complete at the same time. Every event still reaches the client once, and the operation ends once, after them.
 */
class OverlappingEventsSpec extends AbstractSpec {

    static final String SPEC = 'OverlappingEventsSpec'
    static final int COUNT = 2000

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
  events(id: String!): Event!
  failing(id: String!): Event!
}

type Event {
  late: Int!
}
"""

    static volatile ExecutorService fields
    /** Completed when the client has every event of the operation; its source completes a short time later. */
    static final Map<String, CompletableFuture<Boolean>> delivered = new ConcurrentHashMap<>()
    Map<String, AtomicInteger> events = new ConcurrentHashMap<>()

    ConcurrentLinkedQueue<Map> written = new ConcurrentLinkedQueue<>()
    Map<String, CountDownLatch> ended = [:].asSynchronized()
    boolean slowClient

    void setupSpec() {
        fields = Executors.newFixedThreadPool(8)
    }

    void cleanupSpec() {
        fields.shutdownNow()
    }

    void setup() {
        delivered.clear()
    }

    def "#protocol: every event of an overlapping #field arrives once, then the #end (slow client: #slow)"() {
        given:
        def handler = handler(protocol)
        def session = newSession()
        connect(handler, session)
        slowClient = slow

        when:
        subscribe(handler, session, '1', start, field)

        then:
        await('1')
        def mine = written.findAll { it.id == '1' }
        mine*.type == [data] * (mine.size() - 1) + [end]
        List<Integer> numbers = mine.findAll { it.type == data }.collect { it.payload.data[field].late as int }
        numbers.toSet().size() == numbers.size()
        // an error of the source ends the operation at once: graphql-java gives up the events whose fields still run
        end == 'error' || numbers.toSet() == (1..COUNT).toSet()
        // one event at a time on this endpoint, so the order is the order of the source
        protocol != 'apollo' || numbers == numbers.toSorted()

        where:
        protocol | start       | data   | field     | end        | slow
        'ws'     | 'subscribe' | 'next' | 'events'  | 'complete' | false
        'ws'     | 'subscribe' | 'next' | 'events'  | 'complete' | true
        'ws'     | 'subscribe' | 'next' | 'failing' | 'error'    | false
        'apollo' | 'start'     | 'data' | 'events'  | 'complete' | false
        'apollo' | 'start'     | 'data' | 'events'  | 'complete' | true
        'apollo' | 'start'     | 'data' | 'failing' | 'error'    | false
    }

    def "#protocol: a client that ends an overlapping subscription gets no event twice and keeps its connection"() {
        given:
        def handler = handler(protocol)
        def session = newSession()
        connect(handler, session)
        CountDownLatch some = new CountDownLatch(200)
        onWrite = { Map message -> if (message.id == '1') { some.countDown() } }

        when: 'the client ends the operation while events are on their way, and starts another one'
        subscribe(handler, session, '1', start, 'events')
        assert some.await(30, TimeUnit.SECONDS)
        handler.onMessage(JsonOutput.toJson([id: '1', type: stop]), session)
        subscribe(handler, session, '2', start, 'events')

        then:
        await('2')
        written.findAll { it.id == '2' && it.type == data }.collect { it.payload.data.events.late as int }.toSet() == (1..COUNT).toSet()
        List<Integer> first = written.findAll { it.id == '1' && it.type == data }.collect { it.payload.data.events.late as int }
        first.toSet().size() == first.size()
        written.findAll { it.id == '1' && it.type == 'error' }.empty

        where:
        protocol | start       | data   | stop
        'ws'     | 'subscribe' | 'next' | 'complete'
        'apollo' | 'start'     | 'data' | 'stop'
    }

    Closure onWrite = { Map message -> }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'spec.name', value = SPEC)
    static class Resolver {
        String hello() {
            'world'
        }

        /**
         * Completes a short time after the client has the last event, on another thread than the one that writes it. A source
         * that completes while the last field of an event is just completing can leave the operation without an end in
         * graphql-java before 26, and the client can have that event while graphql-java is still completing its field.
         */
        Publisher<Event> events(String id) {
            Mono<Boolean> all = Mono.fromFuture(OverlappingEventsSpec.delivered.computeIfAbsent(id) { new CompletableFuture<Boolean>() })
                    .delayElement(Duration.ofMillis(200))
            numbered().concatWith(all.then(Mono.<Event> empty()))
        }

        Publisher<Event> failing(String id) {
            numbered().concatWith(Flux.error(new IllegalStateException('the source failed')))
        }

        private static Flux<Event> numbered() {
            Flux.range(1, COUNT).map { new Event(it) }
        }
    }

    @Introspected
    @GraphQLType
    static class Event {
        private final int number

        Event(int number) {
            this.number = number
        }

        CompletionStage<Integer> getLate() {
            int value = number
            CompletableFuture.supplyAsync({ value } as java.util.function.Supplier<Integer>, OverlappingEventsSpec.fields)
        }
    }

    private Object handler(String protocol) {
        startContext(SCHEMA, SPEC, ['graphql.graphql-ws.enabled'                  : true,
                                    'graphql.graphql-apollo-ws.enabled'           : true,
                                    'graphql.graphql-apollo-ws.keep-alive-enabled': false])
        applicationContext.registerSingleton(JsonMapper, jsonMapper())
        applicationContext.getBean(protocol == 'ws' ? LibraryGraphQLWsHandler : LibraryGraphQLApolloWsHandler)
    }

    private static void connect(Object handler, WebSocketSession session) {
        handler.onOpen(session, HttpRequest.GET('/graphql-ws'))
        handler.onMessage('{"type":"connection_init"}', session)
    }

    private void subscribe(Object handler, WebSocketSession session, String id, String start, String field) {
        ended.put(id, new CountDownLatch(1))
        handler.onMessage(JsonOutput.toJson([id: id, type: start, payload: [query: "subscription { $field(id: \"$id\") { late } }".toString()]]), session)
    }

    private boolean await(String id) {
        ended.get(id).await(30, TimeUnit.SECONDS)
    }

    /** The test classpath of this module has no JSON codec. */
    private JsonMapper jsonMapper() {
        def text = { Object value ->
            JsonOutput.toJson(value instanceof GraphQLApolloWsResponse
                    ? [type: value.type, id: value.id, payload: value.payload?.specification]
                    : value instanceof GraphQLResponseBody ? value.specification : value)
        }
        JsonMapper json = Stub(JsonMapper)
        json.readValue(_ as String, _ as Argument) >> { String message, Argument type -> new JsonSlurper().parseText(message) }
        json.writeValueAsString(_) >> { args -> text(args[0]) }
        json.writeValueAsBytes(_) >> { args -> text(args[0]).getBytes('UTF-8') }
        json
    }

    private WebSocketSession newSession() {
        def attributes = [:].asSynchronized()
        WebSocketSession session = Stub(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { args -> attributes[args[0].toString()] = args[1]; null }
        session.get(_, _) >> { args -> Optional.ofNullable(attributes[args[0].toString()]) }
        session.send(_) >> { args -> write(new JsonSlurper().parseText(args[0].toString()) as Map) }
        session
    }

    /** A slow client completes each write later, on another thread. */
    private Mono<Void> write(Map message) {
        written << message
        if (message.type in ['next', 'data']
                && events.computeIfAbsent(message.id as String) { new AtomicInteger() }.incrementAndGet() == COUNT) {
            delivered.computeIfAbsent(message.id as String) { new CompletableFuture<Boolean>() }.complete(true)
        }
        onWrite.call(message)
        if (message.type in ['complete', 'error']) {
            ended.get(message.id)?.countDown()
        }
        slowClient ? Mono.<Void> fromRunnable { }.subscribeOn(Schedulers.parallel()) : Mono.<Void> empty()
    }
}
