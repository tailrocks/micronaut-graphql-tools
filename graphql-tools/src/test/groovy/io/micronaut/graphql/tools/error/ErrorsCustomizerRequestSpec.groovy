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
package io.micronaut.graphql.tools.error

import graphql.ExecutionInput
import graphql.GraphQLError
import graphql.GraphqlErrorBuilder
import groovy.json.JsonSlurper
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Order
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.graphql.tools.execution.GraphQLTransport
import io.micronaut.graphql.tools.internal.http.LibraryGraphQLController
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLApolloWsHandler
import io.micronaut.graphql.tools.internal.ws.LibraryGraphQLWsHandler
import io.micronaut.http.HttpRequest
import io.micronaut.http.context.ServerRequestContext
import io.micronaut.http.MediaType
import io.micronaut.http.MutableHttpResponse
import io.micronaut.websocket.WebSocketSession
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The errors customizer receives the request that its errors belong to: the operation name, the locale and the transport request.
 * One operation runs through each transport (HTTP POST and GET, graphql-transport-ws, the Apollo protocol, a direct invocation), and the
 * customizers of one chain keep their order whichever form they implement.
 */
class ErrorsCustomizerRequestSpec extends AbstractSpec {

    static final String SPEC = 'ErrorsCustomizerRequestSpec'
    static final String LANGUAGE = 'fr-CA'

    static final List<Map<String, Object>> CALLS = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  subscription: Subscription
}

type Query {
  boom: String
}

type Subscription {
  items: Item!
  broken: Item!
  idle: Item!
}

type Item {
  boom: String
}
"""

    void setup() {
        CALLS.clear()
        startContext(SCHEMA, SPEC, ['graphql.graphql-ws.enabled': true, 'graphql.graphql-apollo-ws.enabled': true,
                                    'graphql.graphql-apollo-ws.keep-alive-enabled': false])
    }

    void "an HTTP POST gives the customizer its operation name, locale and request"() {
        given:
        String body = '{"query":"query Q { boom }","operationName":"Q"}'
        HttpRequest<String> request = HttpRequest.POST('/graphql', body).contentType(MediaType.APPLICATION_JSON_TYPE)
                .header('Accept-Language', LANGUAGE)

        when:
        def response = Mono.from(controller().post(null, null, null, null, body, request)).block(Duration.ofSeconds(10))

        then:
        errorsOf(response)[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.HTTP
        CALLS[0].httpRequest.is(request)
    }

    void "an HTTP GET gives the customizer its operation name, locale and request"() {
        given:
        HttpRequest<?> request = HttpRequest.GET('/graphql').header('Accept-Language', LANGUAGE)

        when:
        def response = Mono.from(controller().get('query Q { boom }', 'Q', null, null, request)).block(Duration.ofSeconds(10))

        then:
        errorsOf(response)[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.HTTP
        CALLS[0].httpRequest.is(request)
    }

    void "a programmatic execution has no transport request, and the locale of graphql-java when nothing set one"() {
        when:
        def result = invoke('query Q { boom }', [:], 'Q')

        then:
        result.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].locale == Locale.default
        CALLS[0].httpRequest == null
    }

    void "an operation without a name has a null operation name"() {
        when:
        invoke('{ boom }')

        then:
        CALLS.size() == 1
        CALLS[0].operationName == null
    }

    void "an error that never reached a resolver is customized with the request too"() {
        when: 'the document does not parse, so the execution never built its input in the engine'
        def result = invoke('query Q { boom ', [:], 'Q')

        then:
        result.errors.size() == 1
        result.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
    }

    void "a timed-out operation, which never got its input, is customized with the operation name from the request"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['spec.hang'                                  : true,
                                    'micronaut.graphql.tools.execution.timeout': '100ms'])

        when:
        def result = invoke('query Q { boom }', [:], 'Q')

        then:
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        result.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].httpRequest == null
    }

    void "the input that the library rebuilds for a timed-out operation has the default locale and an empty context"() {
        given: 'a contributor would set the locale from the header, but the operation never got to run it'
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['spec.hang'                                  : true,
                                    'micronaut.graphql.tools.execution.timeout': '100ms'])
        HttpRequest<?> request = HttpRequest.GET('/graphql').header('Accept-Language', LANGUAGE)

        when:
        def result = invoke('query Q { boom }', [:], 'Q', request)

        then:
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        CALLS.size() == 1
        CALLS[0].httpRequest.is(request)
        CALLS[0].locale == Locale.default
        CALLS[0].locale != Locale.forLanguageTag(LANGUAGE)
        CALLS[0].contextEmpty
    }

    void "an operation that the executor rejects is customized with the request and an input rebuilt from it"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.executor': 'rejecting'])
        HttpRequest<?> request = HttpRequest.GET('/graphql').header('Accept-Language', LANGUAGE)

        when:
        def result = invoke('query Q { boom }', [:], 'Q', request)

        then:
        result.data == null
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
        result.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].transport == GraphQLTransport.HTTP
        CALLS[0].httpRequest.is(request)
        CALLS[0].locale == Locale.default
        CALLS[0].contextEmpty
    }

    void "graphql-transport-ws gives the customizer the upgrade request for a query and for the events of a subscription"() {
        given:
        HttpRequest<?> upgrade = HttpRequest.GET('/graphql-ws').header('Accept-Language', LANGUAGE)
        List<Map> sent = []
        def session = session(sent)
        def handler = applicationContext.getBean(LibraryGraphQLWsHandler)
        handler.onOpen(session, upgrade)
        handler.onMessage('{"type":"connection_init"}', session)

        when: 'a query with an error'
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"query Q { boom }","operationName":"Q"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '1' && it.type == 'complete' } }
        sent.find { it.id == '1' && it.type == 'next' }.payload.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.WEBSOCKET
        CALLS[0].httpRequest.is(upgrade)

        when: 'an event of a subscription with an error'
        CALLS.clear()
        handler.onMessage('{"id":"2","type":"subscribe","payload":{"query":"subscription S { items { boom } }","operationName":"S"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '2' && it.type == 'complete' } }
        sent.find { it.id == '2' && it.type == 'next' }.payload.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'S'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.WEBSOCKET
        CALLS[0].httpRequest.is(upgrade)
    }

    void "graphql-transport-ws gives the customizer the upgrade request when a publisher signals an error and ends the operation"() {
        given:
        HttpRequest<?> upgrade = HttpRequest.GET('/graphql-ws').header('Accept-Language', LANGUAGE)
        List<Map> sent = []
        def session = session(sent)
        def handler = applicationContext.getBean(LibraryGraphQLWsHandler)
        handler.onOpen(session, upgrade)
        handler.onMessage('{"type":"connection_init"}', session)

        when:
        handler.onMessage('{"id":"3","type":"subscribe","payload":{"query":"subscription B { broken { boom } }","operationName":"B"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '3' && it.type == 'error' } }
        sent.find { it.id == '3' && it.type == 'error' }.payload[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'B'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.WEBSOCKET
        CALLS[0].httpRequest.is(upgrade)
    }

    void "graphql-transport-ws gives the customizer the upgrade request for a subscribe that the operation limit rejects"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['graphql.graphql-ws.enabled': true, 'micronaut.graphql.tools.graphql-ws.max-operations': 1])
        HttpRequest<?> upgrade = HttpRequest.GET('/graphql-ws').header('Accept-Language', LANGUAGE)
        List<Map> sent = []
        def session = session(sent)
        def handler = applicationContext.getBean(LibraryGraphQLWsHandler)
        handler.onOpen(session, upgrade)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"subscription I { idle { boom } }","operationName":"I"}}', session)

        when:
        handler.onMessage('{"id":"2","type":"subscribe","payload":{"query":"subscription S { items { boom } }","operationName":"S"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '2' && it.type == 'error' } }
        sent.find { it.id == '2' && it.type == 'error' }.payload[0].extensions.code == 'TOO_MANY_OPERATIONS'
        sent.find { it.id == '2' && it.type == 'error' }.payload[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'S'
        CALLS[0].query == 'subscription S { items { boom } }'
        CALLS[0].transport == GraphQLTransport.WEBSOCKET
        CALLS[0].httpRequest.is(upgrade)
    }

    void "the customizer of a rejection past the operation limit runs in the context of the operation on a plain executor"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['graphql.graphql-ws.enabled'                  : true, 'micronaut.graphql.tools.graphql-ws.max-operations': 1,
                                    'micronaut.graphql.tools.execution.executor': 'plain'])
        HttpRequest<?> upgrade = HttpRequest.GET('/graphql-ws')
        List<Map> sent = []
        def session = session(sent)
        def handler = applicationContext.getBean(LibraryGraphQLWsHandler)
        handler.onOpen(session, upgrade)
        handler.onMessage('{"type":"connection_init"}', session)
        handler.onMessage('{"id":"1","type":"subscribe","payload":{"query":"subscription I { idle { boom } }","operationName":"I"}}', session)

        when:
        handler.onMessage('{"id":"2","type":"subscribe","payload":{"query":"subscription S { items { boom } }","operationName":"S"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '2' && it.type == 'error' } }
        sent.find { it.id == '2' && it.type == 'error' }.payload[0].extensions.code == 'TOO_MANY_OPERATIONS'
        CALLS.size() == 1
        CALLS[0].operationName == 'S'
        CALLS[0].current.is(upgrade)
    }

    void "the Apollo protocol gives the customizer the upgrade request for a query and for the events of a subscription"() {
        given:
        HttpRequest<?> upgrade = HttpRequest.GET('/graphql-apollo-ws').header('Accept-Language', LANGUAGE)
        List<Map> sent = []
        def session = session(sent)
        def handler = applicationContext.getBean(LibraryGraphQLApolloWsHandler)
        handler.onOpen(session, upgrade)
        handler.onMessage('{"type":"connection_init"}', session)

        when:
        handler.onMessage('{"id":"1","type":"start","payload":{"query":"query Q { boom }","operationName":"Q"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '1' && it.type == 'complete' } }
        sent.find { it.id == '1' && it.type == 'error' }.payload.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'Q'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.WEBSOCKET
        CALLS[0].httpRequest.is(upgrade)

        when:
        CALLS.clear()
        handler.onMessage('{"id":"2","type":"start","payload":{"query":"subscription S { items { boom } }","operationName":"S"}}', session)

        then:
        new PollingConditions(timeout: 10).eventually { assert sent.any { it.id == '2' && it.type == 'complete' } }
        sent.find { it.id == '2' && it.type == 'error' }.payload.errors[0].extensions.trace == CHAIN
        CALLS.size() == 1
        CALLS[0].operationName == 'S'
        CALLS[0].locale == Locale.forLanguageTag(LANGUAGE)
        CALLS[0].transport == GraphQLTransport.WEBSOCKET
        CALLS[0].httpRequest.is(upgrade)
    }

    void "a customizer that implements only the one-argument form is called by the default of the two-argument form"() {
        given:
        GraphQLErrorsCustomizer legacy = { List<GraphQLError> errors -> errors.collect { tag(it, 'legacy') } } as GraphQLErrorsCustomizer
        List<GraphQLError> errors = [GraphqlErrorBuilder.newError().message('boom').build()]

        expect:
        legacy.customize(errors, Mock(GraphQLExecutionRequest))*.extensions.trace == ['legacy']
        legacy.customize(errors)*.extensions.trace == ['legacy']
    }

    static final String CHAIN = 'legacy,aware,after'

    private LibraryGraphQLController controller() {
        applicationContext.getBean(LibraryGraphQLController)
    }

    private static List<Map> errorsOf(MutableHttpResponse<String> response) {
        new JsonSlurper().parseText(response.body()).errors as List<Map>
    }

    private WebSocketSession session(List<Map> sent) {
        def attributes = [:]
        WebSocketSession session = Mock(WebSocketSession)
        session.isOpen() >> true
        session.put(_, _) >> { CharSequence key, Object value -> attributes[key.toString()] = value; null }
        session.get(_, _) >> { CharSequence key, Class type -> Optional.ofNullable(attributes[key.toString()]) }
        session.remove(_) >> { CharSequence key -> attributes.remove(key.toString()); null }
        session.send(_) >> { args ->
            sent << (new JsonSlurper().parseText(args[0] as String) as Map)
            Mono.empty()
        }
        session
    }

    static GraphQLError tag(GraphQLError error, String name) {
        Map<String, Object> extensions = new LinkedHashMap<>(error.extensions ?: [:])
        extensions.put('trace', extensions.containsKey('trace') ? extensions.get('trace') + ',' + name : name)
        GraphqlErrorBuilder.newError().message(error.message).path(error.path).locations(error.locations)
                .extensions(extensions).build()
    }

    @Singleton
    @Order(1)
    @Requires(property = 'spec.name', value = SPEC)
    static class Legacy implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            errors.collect { tag(it, 'legacy') }
        }
    }

    /** Overrides the two-argument form; the library must call that one, so the one-argument form fails the chain when it is called. */
    @Singleton
    @Order(2)
    @Requires(property = 'spec.name', value = SPEC)
    static class Aware implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            throw new UnsupportedOperationException('the library calls the form with the request')
        }

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors, GraphQLExecutionRequest request) {
            ExecutionInput input = request.executionInput
            CALLS << [operationName: input.operationName, query: input.query, locale: input.locale, httpRequest: request.httpRequest,
                      transport    : request.transport, contextEmpty: input.graphQLContext.stream().count() == 0,
                      current      : ServerRequestContext.currentRequest().orElse(null)]
            errors.collect { tag(it, 'aware') }
        }
    }

    /** Throws from the two-argument form: it is skipped, as a one-argument customizer that throws is, and the chain goes on. */
    @Singleton
    @Order(3)
    @Requires(property = 'spec.name', value = SPEC)
    static class FailingAware implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            errors
        }

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors, GraphQLExecutionRequest request) {
            throw new IllegalStateException('customizer bug')
        }
    }

    @Singleton
    @Order(4)
    @Requires(property = 'spec.name', value = SPEC)
    static class After implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            errors.collect { tag(it, 'after') }
        }
    }

    /** The locale of the operation comes from the language of the request, as an application sets it. */
    @Singleton
    @Requires(property = 'spec.name', value = SPEC)
    static class LocaleFromHeader implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            String tag = request.httpRequest?.headers?.get('Accept-Language')
            tag ? input.transform { it.locale(Locale.forLanguageTag(tag)) } : input
        }
    }

    /** Never publishes the input, so the operation times out before the library has built one. */
    @Singleton
    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.hang')
    static class Hanging implements GraphQLExecutionInputCustomizer {
        @Override
        Publisher<ExecutionInput> customize(ExecutionInput executionInput, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.never()
        }
    }

    /** A plain executor that propagates nothing itself: the library must install the context of the operation. */
    @Factory
    @Requires(property = 'spec.name', value = SPEC)
    static class PlainExecutor {
        @Bean(preDestroy = 'shutdownNow')
        @Singleton
        @Named('plain')
        ExecutorService plain() {
            Executors.newSingleThreadExecutor()
        }
    }

    /** An executor that has been shut down: it rejects every operation. */
    @Factory
    @Requires(property = 'spec.name', value = SPEC)
    static class RejectingExecutor {
        @Bean
        @Singleton
        @Named('rejecting')
        ExecutorService rejecting() {
            def executor = Executors.newSingleThreadExecutor()
            executor.shutdown()
            executor
        }
    }

    @Singleton
    @GraphQLRootResolver
    @Requires(property = 'spec.name', value = SPEC)
    static class Resolvers {
        String boom() {
            throw new IllegalStateException('secret detail')
        }

        Publisher<Item> items() {
            Flux.just(new Item())
        }

        Publisher<Item> broken() {
            Flux.error(new IllegalStateException('secret detail'))
        }

        Publisher<Item> idle() {
            Flux.never()
        }
    }

    @GraphQLType
    static class Item {
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC)
    @GraphQLTypeResolver(Item)
    static class ItemResolver {
        String boom(Item item) {
            throw new IllegalStateException('secret detail')
        }
    }
}
