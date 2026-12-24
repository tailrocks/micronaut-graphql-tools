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
package io.micronaut.graphql.tools.execution

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQLError
import graphql.GraphqlErrorBuilder
import io.micronaut.configuration.graphql.DefaultGraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.ConfigurationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData
import io.micronaut.graphql.tools.persisted.PersistedQueryStore
import io.micronaut.graphql.tools.internal.http.LibraryGraphQLController
import io.micronaut.graphql.tools.internal.protection.MutationOverGetException
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.MutableHttpResponse
import io.micronaut.web.router.exceptions.UnsatisfiedQueryValueRouteException
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono
import spock.lang.Unroll

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The persisted queries of the library's invocation (#1839): the modes {@code apq} and {@code allow-list}, the verification of the
 * hash, the store seam, the {@code GET} of a hash without a query, and the guarantee that mode {@code off} adds nothing.
 */
class PersistedQueriesSpec extends AbstractSpec {

    static final String SPEC = 'PersistedQueriesSpec'
    static final String MODE = 'micronaut.graphql.tools.persisted-queries.mode'
    static final String LOCATION = 'micronaut.graphql.tools.persisted-queries.location'
    static final String STORE_SIZE = 'micronaut.graphql.tools.persisted-queries.store-size'
    static final String MAX_CHARACTERS = 'micronaut.graphql.tools.persisted-queries.store-max-characters'
    static final String MAX_LENGTH = 'micronaut.graphql.tools.persisted-queries.max-query-length'
    static final String ALLOWED = 'classpath:persisted-queries/allowed.json'

    static final String HELLO = '{ hello }'
    static final String GREETING = 'query Greeting { hello }'
    static final String MUTATION = 'mutation { bump }'

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  hello: String
}

type Mutation {
  bump: Int
}
"""

    private static String sha256(String text) {
        MessageDigest.getInstance('SHA-256').digest(text.getBytes('UTF-8')).encodeHex().toString()
    }

    private static Map persisted(String hash, Object version = 1) {
        [persistedQuery: [version: version, sha256Hash: hash]]
    }

    private static String header(String hash) {
        '{"persistedQuery":{"version":1,"sha256Hash":"' + hash + '"}}'
    }

    private ExecutionResult run(String query, Map extensions, HttpRequest request = null, MutableHttpResponse response = null) {
        GraphQLInvocationData data = extensions == null ? new GraphQLInvocationData(query, null, [:])
                : new ExtensionsInvocationData(query, null, [:], extensions)
        Mono.from(applicationContext.getBean(GraphQLInvocation).invoke(data, request, response)).block(INVOKE_TIMEOUT)
    }

    private static String code(ExecutionResult result) {
        result.errors[0].extensions?.code
    }

    private static boolean ran(ExecutionResult result) {
        result.errors.isEmpty() && result.getData() == [hello: 'world']
    }

    private static <T extends Throwable> T causeOf(Throwable failure, Class<T> type) {
        for (Throwable cause = failure; cause != null; cause = cause.cause) {
            if (type.isInstance(cause)) {
                return type.cast(cause)
            }
        }
        null
    }

    private void start(Map config = [:]) {
        startContext(SCHEMA, SPEC, config)
    }

    void setup() {
        RecordingStore.reset()
        RecordingCustomizer.SEEN.clear()
        ErrorsRecorder.REQUESTS.clear()
    }

    void "mode off reads no extension, runs the text, and never creates a store"() {
        given:
        start()

        expect: 'a text with a hash runs, as it did before the feature, and so does a text with a malformed extension'
        ran(run(HELLO, persisted(sha256(HELLO))))
        ran(run(HELLO, [persistedQuery: 'not an object']))

        and: 'a hash without a text is not a persisted-query request: the empty query fails like any empty query'
        !run('', persisted(sha256(HELLO))).errors.isEmpty()
        !(code(run('', persisted(sha256(HELLO)))) in PERSISTED_CODES)

        and: 'no store bean was created, so the mode costs nothing'
        applicationContext.getActiveBeanRegistrations(PersistedQueryStore).isEmpty()
    }

    static final List<String> PERSISTED_CODES = [
            GraphQLExecutionErrors.PERSISTED_QUERY_NOT_FOUND, GraphQLExecutionErrors.PERSISTED_QUERY_NOT_SUPPORTED,
            GraphQLExecutionErrors.PERSISTED_QUERY_HASH_MISMATCH, GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED]

    void "apq: a hash that the store does not know is PERSISTED_QUERY_NOT_FOUND, with no data entry"() {
        given:
        start([(MODE): 'apq'])

        when:
        def result = run('', persisted(sha256(HELLO)))

        then:
        code(result) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_FOUND
        result.errors[0].message == 'PersistedQueryNotFound'
        !result.dataPresent
    }

    void "apq: the text and its hash run and are stored, and then the hash alone runs"() {
        given:
        start([(MODE): 'apq'])

        expect:
        ran(run(HELLO, persisted(sha256(HELLO))))
        ran(run('', persisted(sha256(HELLO))))
        applicationContext.getBean(PersistedQueryStore).find(sha256(HELLO)) == HELLO
    }

    void "apq: the hash is compared without regard to letter case, and the store holds it in lower case"() {
        given:
        start([(MODE): 'apq'])

        expect:
        ran(run(HELLO, persisted(sha256(HELLO).toUpperCase())))
        ran(run('', persisted(sha256(HELLO))))
        ran(run('', persisted(sha256(HELLO).toUpperCase())))
        applicationContext.getBean(PersistedQueryStore).find(sha256(HELLO)) == HELLO
    }

    void "apq: a text with an unpaired surrogate does not take the hash of its question-mark form, and the learned entry stays"() {
        given:
        start([(MODE): 'apq'])
        def learned = '{ hello } # ?'
        def malformed = '{ hello } # \uD800'
        def hash = sha256(learned)
        assert malformed.getBytes('UTF-8') == learned.getBytes('UTF-8'): 'getBytes writes ? for the lone surrogate, which is the trap'
        assert ran(run(learned, persisted(hash)))

        when:
        def result = run(malformed, persisted(hash))

        then:
        code(result) == GraphQLExecutionErrors.PERSISTED_QUERY_HASH_MISMATCH
        !ran(result)
        applicationContext.getBean(PersistedQueryStore).find(hash) == learned

        when: 'a text of that kind is not stored when nothing was learned either'
        def fresh = run('{ hello } # \uDC00', persisted(sha256('{ hello } # ?')))

        then:
        code(fresh) == GraphQLExecutionErrors.PERSISTED_QUERY_HASH_MISMATCH
    }

    void "apq: a text that is not the text of the hash is PERSISTED_QUERY_HASH_MISMATCH and is never stored"() {
        given:
        start([(MODE): 'apq'])
        def wrong = sha256('{ other }')

        when:
        def result = run(HELLO, persisted(wrong))

        then:
        code(result) == GraphQLExecutionErrors.PERSISTED_QUERY_HASH_MISMATCH
        !result.dataPresent

        and: 'neither the hash that the client named nor the hash of the text is known'
        code(run('', persisted(wrong))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_FOUND
        code(run('', persisted(sha256(HELLO)))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_FOUND
        applicationContext.getBean(PersistedQueryStore).find(wrong) == null
    }

    @Unroll
    void "apq: the extension #extension is PERSISTED_QUERY_NOT_SUPPORTED"() {
        given:
        start([(MODE): 'apq'])

        expect:
        code(run(HELLO, [persistedQuery: extension])) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_SUPPORTED

        where:
        extension << [
                [version: 2, sha256Hash: '0' * 64],
                [version: '1', sha256Hash: '0' * 64],
                [sha256Hash: '0' * 64],
                [version: 1],
                [version: 1, sha256Hash: '0' * 63],
                [version: 1, sha256Hash: 'g' * 64],
                [version: 1, sha256Hash: 5],
                'text',
                [1]]
    }

    void "apq: a null extension is read as absent, so the text runs and the store is not touched"() {
        given:
        start([(MODE): 'apq', 'spec.store': true])
        def store = applicationContext.getBean(RecordingStore)

        when:
        def result = run(HELLO, [persistedQuery: null])

        then:
        ran(result)
        store.queries.isEmpty()

        and: 'without a text it is not supported, which is not the allow-list code'
        code(run('', [persistedQuery: null])) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_SUPPORTED
    }

    void "allow-list: a null extension is not allowed"() {
        given:
        start([(MODE): 'allow-list', (LOCATION): ALLOWED])

        expect:
        code(run(HELLO, [persistedQuery: null])) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
    }

    void "the messages of not found and not supported are the strings that an Apollo client matches"() {
        given:
        start([(MODE): 'apq'])

        expect:
        run('', persisted(sha256(HELLO))).errors[0].message == 'PersistedQueryNotFound'
        run('', [persistedQuery: 'text']).errors[0].message == 'PersistedQueryNotSupported'
    }

    void "the default store holds at most store-max-characters of learned text, and the least recently used query goes first"() {
        given:
        def first = '{ hello }' + ' ' * 30
        def second = '{ hello }' + ' ' * 31
        def third = '{ hello }' + ' ' * 32
        start([(MODE): 'apq', (MAX_CHARACTERS): 100, (MAX_LENGTH): 60])
        def store = applicationContext.getBean(PersistedQueryStore)

        when: 'three texts of 39 to 41 characters do not fit into 100 together'
        [first, second, third].each { ran(run(it, persisted(sha256(it)))) }

        then:
        store.find(sha256(first)) == null
        store.find(sha256(second)) == second
        store.find(sha256(third)) == third
    }

    @Unroll
    void "the startup fails in apq mode when max-query-length is more than the budget of the default store, with eager-init #eager"() {
        when:
        start([(MODE): 'apq', (MAX_CHARACTERS): 10, (MAX_LENGTH): 20, 'micronaut.graphql.tools.eager-init': eager])

        then:
        def failure = thrown(Exception)
        causeOf(failure, ConfigurationException).message.contains(MAX_CHARACTERS)

        where:
        eager << [true, false]
    }

    void "that budget is not checked in allow-list mode, nor for a store bean of the application"() {
        when:
        start(config)

        then:
        notThrown(Exception)

        where:
        config << [
                [(MODE): 'allow-list', (LOCATION): ALLOWED, (MAX_CHARACTERS): 10, (MAX_LENGTH): 20],
                [(MODE): 'apq', 'spec.store': true, (MAX_CHARACTERS): 10, (MAX_LENGTH): 20]]
    }

    @Unroll
    void "mode #mode fails the startup when the application has two unqualified GraphQLInvocation beans"() {
        when:
        start([(MODE): mode, 'spec.twin': true, 'micronaut.graphql.tools.eager-init': eager])

        then:
        def failure = thrown(Exception)
        def message = causeOf(failure, ConfigurationException).message
        message.contains(MODE)
        message.contains('more than one unqualified GraphQLInvocation')

        where:
        mode         | eager
        'allow-list' | true
        'apq'        | false
    }

    @Unroll
    void "mode #mode fails the startup when the application's GraphQLInvocation replaces the library's"() {
        when:
        start([(MODE): mode, 'spec.replacing': true, 'micronaut.graphql.tools.eager-init': eager])

        then:
        def failure = thrown(Exception)
        def message = causeOf(failure, ConfigurationException).message
        message.contains(MODE)
        message.contains('ReplacingInvocation')

        where:
        mode         | eager
        'allow-list' | true
        'allow-list' | false
        'apq'        | true
        'apq'        | false
    }

    void "mode off starts with the application's GraphQLInvocation"() {
        when:
        start(['spec.replacing': true])

        then:
        applicationContext.getBean(GraphQLInvocation) instanceof ReplacingInvocation
    }

    void "apq: a request without the extension runs as it does with mode off, and the store is not touched"() {
        given:
        start([(MODE): 'apq'])

        expect:
        ran(run(HELLO, null))
        ran(run(HELLO, [trace: true]))
        applicationContext.getBean(PersistedQueryStore).find(sha256(HELLO)) == null
    }

    void "apq: a text longer than max-query-length runs and is not stored"() {
        given:
        start([(MODE): 'apq', 'micronaut.graphql.tools.persisted-queries.max-query-length': 8])

        expect:
        ran(run(HELLO, persisted(sha256(HELLO))))
        applicationContext.getBean(PersistedQueryStore).find(sha256(HELLO)) == null
        code(run('', persisted(sha256(HELLO)))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_FOUND
    }

    void "apq: the default store is bounded and drops the least recently used query"() {
        given:
        start([(MODE): 'apq', (STORE_SIZE): 2])
        def queries = ['{ hello }', '{ hello  }', '{ hello   }']

        when:
        queries.each { assert ran(run(it, persisted(sha256(it)))) }
        def store = applicationContext.getBean(PersistedQueryStore)

        then:
        store.find(sha256(queries[0])) == null
        store.find(sha256(queries[1])) == queries[1]
        store.find(sha256(queries[2])) == queries[2]
    }

    void "apq: the answer to a missing hash may not be cached"() {
        given:
        start([(MODE): 'apq'])
        MutableHttpResponse response = HttpResponse.ok()

        when:
        run('', persisted(sha256(HELLO)), HttpRequest.GET('/graphql'), response)

        then:
        response.header(HttpHeaders.CACHE_CONTROL) == 'no-store'
    }

    void "apq: a mutation stored by a POST is still refused over GET"() {
        given:
        start([(MODE): 'apq'])
        def hash = sha256(MUTATION)

        expect:
        run(MUTATION, persisted(hash), HttpRequest.POST('/graphql', '')).errors.isEmpty()

        when:
        run('', persisted(hash), HttpRequest.GET('/graphql'))

        then:
        def failure = thrown(Exception)
        causeOf(failure, MutationOverGetException) != null
    }

    void "apq: a stored document whose first operation is a mutation is refused over GET with an empty operation name"() {
        given:
        start([(MODE): 'apq'])
        def document = "$MUTATION query Other { __typename }".toString()
        def hash = sha256(document)
        run(document, persisted(hash), HttpRequest.POST('/graphql', ''))

        when:
        Mono.from(applicationContext.getBean(GraphQLInvocation)
                .invoke(new ExtensionsInvocationData('', '', [:], persisted(hash)), HttpRequest.GET('/graphql'), null)).block(INVOKE_TIMEOUT)

        then:
        def failure = thrown(Exception)
        causeOf(failure, MutationOverGetException) != null
    }

    void "a persisted-query failure goes through the errors customizers, with the request of the operation"() {
        given:
        start([(MODE): 'allow-list', (LOCATION): ALLOWED, 'spec.errors': true])

        when:
        def result = run(HELLO, [persistedQuery: [version: 1, sha256Hash: '0' * 64]])

        then:
        code(result) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        result.errors[0].message == 'customized'
        ErrorsRecorder.REQUESTS.size() == 1
        ErrorsRecorder.REQUESTS[0].executionInput.query == HELLO
        ErrorsRecorder.REQUESTS[0].executionInput.extensions.persistedQuery.sha256Hash == '0' * 64
    }

    void "apq: the customizer sees the stored text, and the store is not called on the subscribing thread"() {
        given:
        start([(MODE): 'apq', 'spec.store': true, 'spec.customizer': true])
        def store = applicationContext.getBean(RecordingStore)
        store.queries[sha256(HELLO)] = HELLO

        when:
        def result = run('', persisted(sha256(HELLO)))

        then:
        ran(result)
        RecordingCustomizer.SEEN == [HELLO]
        RecordingStore.THREADS.size() == 1
        RecordingStore.THREADS[0] != Thread.currentThread().name
    }

    void "allow-list: a hash of the file runs, in either letter case, with no text or the stored one"() {
        given:
        start([(MODE): 'allow-list', (LOCATION): ALLOWED])

        expect:
        ran(run('', persisted(sha256(HELLO))))
        ran(run(HELLO, persisted(sha256(HELLO).toUpperCase())))
        ran(run('', persisted(sha256(GREETING))))
    }

    void "allow-list: every other request is PERSISTED_QUERY_NOT_ALLOWED, and nothing is stored"() {
        given:
        start([(MODE): 'allow-list', (LOCATION): ALLOWED])
        def other = '{ hello __typename }'

        expect: 'a text without a hash, a text with the hash of another text, an unknown hash, and no extension at all'
        code(run(HELLO, null)) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        code(run(HELLO, [trace: true])) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        code(run('', null)) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        code(run(other, persisted(sha256(other)))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        code(run(other, persisted(sha256(HELLO)))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        code(run('', persisted(sha256(other)))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        code(run('', persisted(sha256(MUTATION)))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        !run(other, persisted(sha256(other))).dataPresent
        applicationContext.getBean(PersistedQueryStore).find(sha256(other)) == null
    }

    void "allow-list: a malformed extension is PERSISTED_QUERY_NOT_SUPPORTED"() {
        given:
        start([(MODE): 'allow-list', (LOCATION): ALLOWED])

        expect:
        code(run('', [persistedQuery: [version: 1, sha256Hash: 'abc']])) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_SUPPORTED
    }

    void "the file also seeds the store in apq mode, and its entries are never dropped"() {
        given:
        start([(MODE): 'apq', (LOCATION): ALLOWED, (STORE_SIZE): 1])

        expect:
        ran(run('', persisted(sha256(HELLO))))
        ran(run('{ hello  }', persisted(sha256('{ hello  }'))))
        ran(run('{ hello   }', persisted(sha256('{ hello   }'))))
        ran(run('', persisted(sha256(HELLO))))
        ran(run('', persisted(sha256(GREETING))))
    }

    void "a store bean of the application replaces the default, and allow-list never writes to it"() {
        given:
        start([(MODE): 'allow-list', 'spec.store': true])
        def store = applicationContext.getBean(RecordingStore)
        store.queries[sha256(HELLO)] = HELLO

        expect:
        applicationContext.getBean(PersistedQueryStore).is(store)
        ran(run('', persisted(sha256(HELLO))))
        code(run('{ other }', persisted(sha256('{ other }')))) == GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED
        RecordingStore.CALLS == ['find', 'find']
    }

    void "a store bean of the application in apq mode gets one put for a verified text and none for a mismatch"() {
        given:
        start([(MODE): 'apq', 'spec.store': true])

        when:
        run(HELLO, persisted(sha256(HELLO)))
        run(HELLO, persisted(sha256('{ other }')))

        then:
        RecordingStore.CALLS == ['find', 'put', 'find']
    }

    void "a store that fails answers the generic error and the operation does not run"() {
        given:
        start([(MODE): 'apq', 'spec.failing': true])

        when:
        def result = run('', persisted(sha256(HELLO)))

        then:
        code(result) == GraphQLExecutionErrors.INTERNAL_ERROR
        !result.errors[0].message.contains('store down')
    }

    @Unroll
    void "the startup fails for a setup that can never work: #fragment"() {
        when:
        start([(MODE): 'allow-list'] + config)
        applicationContext.getBean(GraphQLInvocation)

        then:
        def failure = thrown(Exception)
        causeOf(failure, ConfigurationException).message.contains(fragment)

        where:
        config                                                                      | fragment
        [:]                                                                         | 'holds no query'
        [(LOCATION): 'classpath:persisted-queries/none.json']                       | 'names no readable resource'
        [(LOCATION): 'persisted-queries/allowed.json']                              | "must start with 'classpath:' or 'file:'"
        [(LOCATION): 'classpath:persisted-queries/bad-key.json']                    | "'abc' is not a SHA-256 hash"
        [(LOCATION): 'classpath:persisted-queries/bad-value.json']                  | 'is not the text of a query'
        [(LOCATION): 'classpath:persisted-queries/not-an-object.json']              | 'not a JSON object'
        [(LOCATION): ALLOWED, 'spec.store': true]                                   | 'has its own PersistedQueryStore bean'
    }

    void "the GET of a hash without a query reaches the execution when persisted queries are on"() {
        given:
        start([(MODE): 'apq'])
        def controller = applicationContext.getBean(LibraryGraphQLController)

        when:
        def response = Mono.from(controller.get(null, null, null, header(sha256(HELLO)),
                HttpRequest.GET('/graphql').header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON))).block(INVOKE_TIMEOUT)

        then:
        response.status() == HttpStatus.OK
        response.body().contains('PERSISTED_QUERY_NOT_FOUND')
        !response.body().contains('"data"')
        response.header(HttpHeaders.CACHE_CONTROL) == 'no-store'
    }

    void "the GET of a hash without a query answers 400 under application/graphql-response+json, as every response without data"() {
        given:
        start([(MODE): 'apq'])
        def controller = applicationContext.getBean(LibraryGraphQLController)

        when:
        def response = Mono.from(controller.get(null, null, null, header(sha256(HELLO)),
                HttpRequest.GET('/graphql').header(HttpHeaders.ACCEPT, 'application/graphql-response+json'))).block(INVOKE_TIMEOUT)

        then:
        response.status() == HttpStatus.BAD_REQUEST
        response.body().contains('PERSISTED_QUERY_NOT_FOUND')
    }

    void "with persisted queries off a GET without a query is still the 400 of a missing parameter"() {
        given:
        start()
        def controller = applicationContext.getBean(LibraryGraphQLController)

        when:
        controller.get(null, null, null, header(sha256(HELLO)), HttpRequest.GET('/graphql'))

        then:
        def failure = thrown(UnsatisfiedQueryValueRouteException)
        failure.message.contains('Required QueryValue [query] not specified')
    }

    void "a GET with the query and the hash stores the query, and a later GET with the hash alone runs"() {
        given:
        start([(MODE): 'apq'])
        def controller = applicationContext.getBean(LibraryGraphQLController)

        when:
        def stored = Mono.from(controller.get(HELLO, null, null, header(sha256(HELLO)), HttpRequest.GET('/graphql'))).block(INVOKE_TIMEOUT)
        def served = Mono.from(controller.get(null, null, null, header(sha256(HELLO)), HttpRequest.GET('/graphql'))).block(INVOKE_TIMEOUT)

        then:
        stored.body().contains('"hello":"world"')
        served.body().contains('"hello":"world"')
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Roots {
        String hello() {
            'world'
        }

        int bump() {
            1
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.store', value = 'true')
    @Singleton
    static class RecordingStore implements PersistedQueryStore {
        static final List<String> CALLS = new CopyOnWriteArrayList<>()
        static final List<String> THREADS = new CopyOnWriteArrayList<>()
        final Map<String, String> queries = new ConcurrentHashMap<>()

        static void reset() {
            CALLS.clear()
            THREADS.clear()
        }

        @Override
        String find(String hash) {
            CALLS << 'find'
            THREADS << Thread.currentThread().name
            queries.get(hash)
        }

        @Override
        void put(String hash, String query) {
            CALLS << 'put'
            queries.put(hash, query)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.failing', value = 'true')
    @Singleton
    static class FailingStore implements PersistedQueryStore {
        @Override
        String find(String hash) {
            throw new IllegalStateException('store down')
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.customizer', value = 'true')
    @Singleton
    static class RecordingCustomizer implements GraphQLExecutionInputCustomizer {
        static final List<String> SEEN = new CopyOnWriteArrayList<>()

        @Override
        Publisher<ExecutionInput> customize(ExecutionInput executionInput, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            SEEN << executionInput.query
            Mono.just(executionInput)
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.replacing', value = 'true')
    @Singleton
    @Replaces(DefaultGraphQLInvocation)
    static class ReplacingInvocation implements GraphQLInvocation {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData invocationData, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.empty()
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.twin', value = 'true')
    @Singleton
    static class TwinInvocation implements GraphQLInvocation {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData invocationData, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.empty()
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.twin', value = 'true')
    @Singleton
    static class OtherTwinInvocation implements GraphQLInvocation {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData invocationData, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.empty()
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Requires(property = 'spec.errors', value = 'true')
    @Singleton
    static class ErrorsRecorder implements GraphQLErrorsCustomizer {
        static final List<GraphQLExecutionRequest> REQUESTS = new CopyOnWriteArrayList<>()

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            throw new IllegalStateException('the library calls the form with the request')
        }

        @Override
        List<GraphQLError> customize(List<GraphQLError> errors, GraphQLExecutionRequest request) {
            REQUESTS << request
            errors.collect { GraphqlErrorBuilder.newError().message('customized').extensions(it.extensions).build() }
        }
    }

}
