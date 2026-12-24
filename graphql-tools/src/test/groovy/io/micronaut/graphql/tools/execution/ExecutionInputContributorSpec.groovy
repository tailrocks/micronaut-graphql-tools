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
import graphql.GraphQLContext
import graphql.GraphqlErrorException
import graphql.execution.ExecutionId
import graphql.schema.DataFetchingEnvironment
import io.micronaut.graphql.tools.internal.execution.ExecutionState
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Order
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.intellij.lang.annotations.Language
import spock.util.concurrent.PollingConditions

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The input contributors: what they set on the input reaches the resolvers, the order, the thread, the context, what a fresh
 * input keeps, and the failure rules.
 */
class ExecutionInputContributorSpec extends AbstractSpec {

    static final String SPEC = 'ExecutionInputContributorSpec'
    static final String FRESH = SPEC + '.fresh'
    static final String CONTEXT_VALUES = SPEC + '(\\.fresh)?'
    static final String LATE = SPEC + '.late-'
    static final String ANY = SPEC + '(\\.(fresh|alone|reject|explode|nothing|none|blocked|late-reject|late-explode))?'

    static final List<String> CALLS = Collections.synchronizedList([])
    static final List<Thread> THREADS = Collections.synchronizedList([])
    static final List<Object> SEEN = Collections.synchronizedList([])
    static final List<String> RESOLVED = Collections.synchronizedList([])
    static final AtomicInteger BATCHES = new AtomicInteger()
    static final List<CompletableFuture<String>> HANGING_FUTURES = Collections.synchronizedList([])
    static final List<ExecutionState> HANGING_STATES = Collections.synchronizedList([])
    static volatile CountDownLatch entered = new CountDownLatch(1)
    static volatile CountDownLatch release = new CountDownLatch(1)

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  inputLocale: String
  inputExecutionId: String
  inputRoot: String
  inputLocalContext: String
  inputLegacyContext: String
  fromContext(key: String!): String
  hang: String
}
"""

    @Language('GraphQL')
    static final String BOOK_SCHEMA = SCHEMA + """
extend type Query {
  book: String
}
"""

    void setup() {
        CALLS.clear()
        THREADS.clear()
        SEEN.clear()
        RESOLVED.clear()
        BATCHES.set(0)
        HANGING_FUTURES.clear()
        HANGING_STATES.clear()
        entered = new CountDownLatch(1)
        release = new CountDownLatch(1)
    }

    void cleanup() {
        release.countDown()
    }

    private ExecutionResult run(String query = '{ inputLocale inputExecutionId inputRoot inputLocalContext }') {
        invoke(query)
    }

    void "what a contributor sets on the input reaches the resolvers"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ inputLocale inputExecutionId inputRoot inputLocalContext }')

        then:
        result.errors.isEmpty()
        result.data == [inputLocale: 'fr-CA', inputExecutionId: 'exec-1', inputRoot: 'early+late', inputLocalContext: 'local']
    }

    void "the legacy context object reaches the resolvers on the graphql-java lines that read it"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ inputLegacyContext }')

        then:
        result.errors.isEmpty()
        result.data == [inputLegacyContext: 'legacy']
    }

    void "contributors run once per execution, in order, each one on the input of the one before, on the execution executor and inside the propagated context"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def scope = PropagatedContext.getOrEmpty().plus(new Marker('request-1')).propagate()
        try {
            run()
            run()
        } finally {
            scope.close()
        }

        then: 'twice, not once per field, in the order of @Order'
        CALLS == ['early', 'late', 'early', 'late']

        and: 'off the calling thread, with the context of the caller'
        THREADS.every { it != Thread.currentThread() }
        SEEN.findAll { it instanceof Marker }.size() == 2

        and: 'the request view holds the input that the contributor received'
        SEEN.findAll { it == 'view-is-input' }.size() == 2
    }

    void "a contributor runs after the context contributors and sees their values"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        run()

        then:
        SEEN.contains('context-value:from-context-contributor')
    }

    void "a contributor that returns a fresh input keeps the context, with the values of the context contributors, and the registry of the execution"() {
        given:
        startContext(BOOK_SCHEMA, FRESH)

        when:
        def result = run('{ inputLocale inputRoot fromContext(key: "ctx") book }')

        then: 'what the contributor set is there, the context values and the batch loader of the library too'
        result.errors.isEmpty()
        result.data == [inputLocale: 'de', inputRoot: 'fresh', fromContext: 'from-context-contributor', book: 'book-1']
        BATCHES.get() == 1
    }

    void "a fresh input works without batch loader beans and without context contributors, and the library's state survives in it"() {
        given:
        startContext(SCHEMA, SPEC + '.alone', ['micronaut.graphql.tools.execution.timeout': '1s'])

        when:
        def result = run('{ inputLocale inputRoot }')

        then:
        result.errors.isEmpty()
        result.data == [inputLocale: 'it', inputRoot: 'alone']

        when: 'the timeout fires on a field that never completes'
        def timedOut = run('{ hang }')

        then:
        timedOut.errors.size() == 1
        timedOut.errors[0].extensions.code == 'EXECUTION_TIMEOUT'

        and: 'the state that the library keeps in the context ends the field, and the future of the resolver is left alone'
        new PollingConditions(timeout: 10).eventually {
            assert HANGING_STATES.size() == 1 && HANGING_STATES[0].cancelled && HANGING_STATES[0].pendingStages() == 0
        }
        HANGING_FUTURES.size() == 1
        !HANGING_FUTURES[0].done
    }

    void "a fresh input keeps the operation name and the variables that it carries"() {
        given:
        startContext(SCHEMA, SPEC + '.alone')

        when:
        def result = invoke('query First { inputRoot } query Second { inputLocale }', [:], 'Second')

        then:
        result.errors.isEmpty()
        result.data == [inputLocale: 'it']
    }

    void "a contributor that fails after an earlier one transformed the input answers the failure and skips the later ones"() {
        given:
        startContext(SCHEMA, name)

        when:
        def result = run()

        then:
        result.data == null
        result.errors.size() == 1
        result.errors[0].extensions.code == code
        !result.errors[0].message.contains('secret detail')
        CALLS == ['first', 'failing']
        RESOLVED.isEmpty()

        where:
        name             | code
        LATE + 'reject'  | 'FORBIDDEN'
        LATE + 'explode' | 'INTERNAL_ERROR'
    }

    void "a timeout that fires while an input contributor blocks answers EXECUTION_TIMEOUT and no resolver runs after it"() {
        given:
        startContext(SCHEMA, SPEC + '.blocked', ['micronaut.graphql.tools.execution.timeout': '100ms'])

        when:
        def pending = invokeAsync('{ inputLocale }').toFuture()
        assert entered.await(10, TimeUnit.SECONDS)
        def result = pending.get(10, TimeUnit.SECONDS)

        then:
        result.errors.size() == 1
        result.errors[0].extensions.code == 'EXECUTION_TIMEOUT'

        when: 'the contributors return after the answer'
        release.countDown()
        new PollingConditions(timeout: 10).eventually { assert CALLS == ['blocking', 'after-blocking'] }
        Thread.sleep(300)

        then: 'the execution does not start'
        RESOLVED.isEmpty()
    }

    void "a GraphQLError thrown by a contributor is the only error and no resolver runs"() {
        given:
        startContext(SCHEMA, SPEC + '.reject')

        when:
        def result = run()

        then:
        result.data == null
        result.errors.size() == 1
        result.errors[0].message == 'not allowed'
        result.errors[0].extensions.code == 'FORBIDDEN'
        RESOLVED.isEmpty()
    }

    void "any other exception of a contributor becomes one generic error and is logged, without its message"() {
        given:
        startContext(SCHEMA, SPEC + '.explode')

        when:
        def result = run()

        then:
        result.data == null
        result.errors.size() == 1
        !result.errors[0].message.contains('secret detail')
        result.errors[0].extensions.code == 'INTERNAL_ERROR'
        RESOLVED.isEmpty()
    }

    void "a contributor that returns null is a bug: the same generic error, and the later contributors do not run"() {
        given:
        startContext(SCHEMA, SPEC + '.nothing')

        when:
        def result = run()

        then:
        result.data == null
        result.errors.size() == 1
        result.errors[0].extensions.code == 'INTERNAL_ERROR'
        CALLS == ['nothing']
    }

    void "without contributor beans the input is the one the library built"() {
        given:
        startContext(SCHEMA, SPEC + '.none')

        when:
        def result = run('{ inputLocale inputRoot inputLocalContext }')

        then:
        result.errors.isEmpty()
        result.data == [inputLocale: Locale.default.toLanguageTag(), inputRoot: null, inputLocalContext: null]
    }

    /** A fresh input carries what the library does not copy: the query, the operation name, the variables and the extensions. */
    private static ExecutionInput.Builder fresh(ExecutionInput input) {
        ExecutionInput.newExecutionInput().query(input.query).operationName(input.operationName).variables(input.variables)
                .extensions(input.extensions)
    }

    record Marker(String id) implements PropagatedContextElement {
    }

    @Requires(property = 'spec.name', pattern = CONTEXT_VALUES)
    @Singleton
    static class ContextValues implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            context.put('ctx', 'from-context-contributor')
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Order(5)
    static class Late implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'late'
            THREADS << Thread.currentThread()
            SEEN << ('context-value:' + input.graphQLContext.get('ctx'))
            SEEN << (request.executionInput.is(input) ? 'view-is-input' : 'view-is-not-input')
            input.transform { it.root(input.root + '+late') }
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @Order(-5)
    static class Early implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'early'
            THREADS << Thread.currentThread()
            SEEN.addAll(PropagatedContext.getOrEmpty().findAll(Marker).toList())
            input.transform {
                it.locale(Locale.forLanguageTag('fr-CA')).executionId(ExecutionId.from('exec-1')).root('early')
                        .localContext('local').context('legacy')
            }
        }
    }

    @Requires(property = 'spec.name', value = FRESH)
    @Singleton
    static class Fresh implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            fresh(input).locale(Locale.GERMAN).root('fresh').build()
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.alone')
    @Singleton
    static class Alone implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            fresh(input).locale(Locale.ITALIAN).root('alone').build()
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.reject')
    @Singleton
    static class Rejecting implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            throw GraphqlErrorException.newErrorException().message('not allowed').extensions([code: 'FORBIDDEN']).build()
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.explode')
    @Singleton
    static class Exploding implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            throw new IllegalStateException('secret detail')
        }
    }

    @Requires(property = 'spec.name', pattern = LATE + '.*')
    @Singleton
    @Order(1)
    static class First implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'first'
            input.transform { it.locale(Locale.FRENCH).root('first') }
        }
    }

    @Requires(property = 'spec.name', value = LATE + 'reject')
    @Singleton
    @Order(2)
    static class FailingWithError implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'failing'
            throw GraphqlErrorException.newErrorException().message('not allowed').extensions([code: 'FORBIDDEN']).build()
        }
    }

    @Requires(property = 'spec.name', value = LATE + 'explode')
    @Singleton
    @Order(2)
    static class FailingWithException implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'failing'
            throw new IllegalStateException('secret detail')
        }
    }

    @Requires(property = 'spec.name', pattern = LATE + '.*')
    @Singleton
    @Order(3)
    static class SkippedAfterFailure implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'skipped'
            input
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.blocked')
    @Singleton
    @Order(0)
    static class Blocking implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'blocking'
            entered.countDown()
            release.await(30, TimeUnit.SECONDS)
            input
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.blocked')
    @Singleton
    @Order(1)
    static class AfterBlocking implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'after-blocking'
            input
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.nothing')
    @Singleton
    @Order(1)
    static class Nothing implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'nothing'
            null
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.nothing')
    @Singleton
    @Order(2)
    static class AfterNothing implements GraphQLExecutionInputContributor {
        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            CALLS << 'after-nothing'
            input
        }
    }

    @Requires(property = 'spec.name', value = FRESH)
    @Singleton
    static class BookLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            BATCHES.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { 'book-' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = ANY)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        String inputLocale(DataFetchingEnvironment environment) {
            RESOLVED << 'inputLocale'
            environment.locale?.toLanguageTag()
        }

        String inputExecutionId(DataFetchingEnvironment environment) { environment.executionId?.toString() }

        String inputRoot(DataFetchingEnvironment environment) { environment.root }

        String inputLocalContext(DataFetchingEnvironment environment) { environment.localContext }

        String inputLegacyContext(DataFetchingEnvironment environment) { environment.context }

        CompletionStage<String> hang(DataFetchingEnvironment environment) {
            HANGING_STATES << ExecutionState.of(environment.graphQlContext)
            def future = new CompletableFuture<String>()
            HANGING_FUTURES << future
            future
        }

        String fromContext(String key, DataFetchingEnvironment environment) { environment.graphQlContext.get(key) }
    }

    @Requires(property = 'spec.name', value = FRESH)
    @Singleton
    @GraphQLRootResolver
    static class BookQuery {
        CompletionStage<String> book(DataLoader<String, String> loader) { loader.load('1') }
    }

}
