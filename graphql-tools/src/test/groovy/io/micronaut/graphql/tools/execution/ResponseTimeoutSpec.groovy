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
import graphql.GraphQL
import graphql.GraphQLContext
import graphql.GraphQLError
import graphql.GraphqlErrorBuilder
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.BeanProvider
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutScheduler
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.core.io.buffer.ReadBufferFactory
import io.micronaut.http.multipart.CompletedAttribute
import io.micronaut.http.multipart.FormFieldMetadata
import io.micronaut.inject.qualifiers.Qualifiers
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono
import spock.util.concurrent.PollingConditions

import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Function

/** {@code execution.response-timeout}: the wait after the root resolvers returned. */
class ResponseTimeoutSpec extends AbstractSpec {

    static final String SPEC = 'ResponseTimeoutSpec'

    static final Object UNUSED_FILE = CompletedAttribute.create(FormFieldMetadata.EMPTY, ReadBufferFactory.jdkFactory.copyOf('a', StandardCharsets.UTF_8))

    static final List<String> CALLS = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
}

type Query {
  late: Node
  slowRoot: String
  forever: String
  stubborn: String
}

type Mutation {
  later: String
  nesting: String
  write: String
}

type Node {
  child: String
  label: String
}
"""

    void setup() {
        CALLS.clear()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms'])
    }

    static <T> CompletionStage<T> after(T value) {
        CompletableFuture.supplyAsync({ CALLS << 'late done'; value }, CompletableFuture.delayedExecutor(700, TimeUnit.MILLISECONDS))
    }

    void "a query that is too late is answered with a timeout and fetches no further field"() {
        when:
        def result = invoke('{ late { child } }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']

        when:
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done'] }
        sleep(300)

        then:
        CALLS == ['late done']
    }

    void "a query that a provider resolved from another text is cancelled as a query"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms', 'spec.stored.late': true])

        when:
        def result = invoke('stored:late')

        then:
        result.errors*.message == ['The operation did not answer within PT0.2S and was cancelled.']

        and: 'its slow field is done before the next test, and no field below it was fetched'
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done'] }
    }

    @Requires(property = 'spec.stored.late', value = 'true')
    @Factory
    static class StoredQueries {
        @Bean
        @Singleton
        GraphQLDocumentProviderDecorator stored() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                next.apply(input.query == 'stored:late' ? input.transform { it.query('{ late { child } }') } : input)
            } as GraphQLDocumentProviderDecorator
        }
    }

    void "a mutation that is too late is answered with a timeout and goes on"() {
        when:
        def result = invoke('mutation { later write }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done', 'write'] }
    }

    void "execution.timeout still ends a mutation that went on after its answer"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms',
                                    'micronaut.graphql.tools.execution.timeout'         : '400ms'])

        when:
        def result = invoke('mutation { later write }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']

        when:
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done'] }
        sleep(300)

        then:
        CALLS == ['late done']
    }

    void "execution.timeout ends a mutation whose early answer still waits for a thread"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms',
                                    'micronaut.graphql.tools.execution.timeout'         : '400ms',
                                    'micronaut.graphql.tools.execution.executor'        : 'one-thread',
                                    'spec.one.thread'                                   : true])
        def executor = applicationContext.getBean(ExecutorService, Qualifiers.byName('one-thread'))
        def release = new CountDownLatch(1)

        when: 'the only thread is taken after it started the mutation, until both timers fired'
        def pending = invokeAsync('mutation { later write }').toFuture()
        executor.submit({ release.await() } as Runnable)
        sleep(550)
        release.countDown()

        then:
        pending.get(10, TimeUnit.SECONDS).errors*.extensions.code == ['EXECUTION_TIMEOUT']

        when:
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done'] }
        sleep(300)

        then:
        CALLS == ['late done']
    }

    @Requires(property = 'spec.one.thread', value = 'true')
    @Factory
    static class OneThread {
        @Bean(preDestroy = 'shutdownNow')
        @Singleton
        @Named('one-thread')
        ExecutorService oneThread() {
            Executors.newSingleThreadExecutor()
        }
    }

    void "an errors customizer words the early answer of a #kind, with #executor as executor"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms',
                                    'micronaut.graphql.tools.execution.executor'        : executor,
                                    'spec.own.wording'                                  : true])

        when:
        def result = invoke(operation)

        then:
        result.errors*.message == ['Too slow']
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']

        and:
        new PollingConditions(timeout: 5).eventually { assert CALLS == calls }

        where:
        kind       | executor   | operation                | calls
        'query'    | 'blocking' | '{ late { child } }'     | ['late done']
        'mutation' | 'blocking' | 'mutation { later write }' | ['late done', 'write']
        'query'    | 'none'     | '{ late { child } }'     | ['late done']
        'mutation' | 'none'     | 'mutation { later write }' | ['late done', 'write']
    }

    @Requires(property = 'spec.own.wording', value = 'true')
    @Singleton
    static class OwnWording implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            errors.collect { error ->
                error.extensions?.code == 'EXECUTION_TIMEOUT'
                        ? GraphqlErrorBuilder.newError().message('Too slow').extensions(error.extensions).build()
                        : error
            }
        }
    }

    void "a query stays a query when a request observer is installed"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms', 'spec.observed': true])

        when:
        def result = invoke('{ late { child } }')

        then:
        result.errors*.message == ['The operation did not answer within PT0.2S and was cancelled.']
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done'] }
    }

    @Requires(property = 'spec.observed', value = 'true')
    @Singleton
    static class Observer implements GraphQLRequestObserver {
        @Override
        Object start(GraphQLContext context) {
            'token'
        }

        @Override
        void end(Object token, String operationName, String operationType, ExecutionResult result, Throwable failure,
                 GraphQLContext context) {
        }
    }

    void "a query whose early answer waits for a thread fetches no further field"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms',
                                    'micronaut.graphql.tools.execution.timeout'         : '400ms',
                                    'micronaut.graphql.tools.execution.executor'        : 'one-thread',
                                    'spec.one.thread'                                   : true])
        def executor = applicationContext.getBean(ExecutorService, Qualifiers.byName('one-thread'))
        def release = new CountDownLatch(1)

        when: 'the only thread is taken until the slow field has its value'
        def pending = invokeAsync('{ late { child } }').toFuture()
        executor.submit({ release.await() } as Runnable)
        sleep(1200)
        def calls = new ArrayList(CALLS)
        release.countDown()

        then:
        calls == ['late done']
        pending.get(10, TimeUnit.SECONDS).errors*.extensions.code == ['EXECUTION_TIMEOUT']
    }

    void "a query with a file in a variable that it does not declare is limited"() {
        when:
        def result = invoke('{ late { child } }', [spare: CompletedAttribute.create(FormFieldMetadata.EMPTY, ReadBufferFactory.jdkFactory.copyOf('a', StandardCharsets.UTF_8))])

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done'] }
    }

    void "variables that are nested very deep do not fail the operation"() {
        given:
        def deep = []
        50_000.times { deep = [deep] }

        when:
        def result = invoke('mutation { later write }', [spare: deep])

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done', 'write'] }
    }

    void "a query that is resolved after its early answer is cancelled then"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms', 'spec.slow.lookup': true,
                                    'spec.counted': true])

        when:
        def result = invoke('{ late { child } }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']

        when: 'the document comes after the answer'
        sleep(1500)

        then: 'graphql-java never starts the operation, so no fetcher of the application runs either'
        CALLS.isEmpty()
    }

    void "a getter below a late field is not read after the answer"() {
        when:
        def result = invoke('{ late { label } }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']

        when:
        sleep(1200)

        then:
        !CALLS.contains('label')
    }

    void "no timer is left when the execution timeout answers a request with a file whose document never comes"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '100ms',
                                    'micronaut.graphql.tools.execution.timeout'         : '500ms',
                                    'spec.never.lookup'                                 : true])
        def scheduler = applicationContext.getBean(TimeoutScheduler)

        when:
        def result = invoke('{ late { child } }', [spare: UNUSED_FILE])

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        new PollingConditions(timeout: 5).eventually { assert scheduler.queue.isEmpty() }
    }

    void "no timer is left when the caller cancels a request with a file whose document never comes"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '100ms', 'spec.never.lookup': true])
        def scheduler = applicationContext.getBean(TimeoutScheduler)

        when:
        def subscription = Mono.from(invokeAsync('{ late { child } }', [spare: UNUSED_FILE])).subscribe()

        then:
        new PollingConditions(timeout: 5).eventually { assert !scheduler.queue.isEmpty() }

        when:
        subscription.dispose()

        then:
        new PollingConditions(timeout: 5).eventually { assert scheduler.queue.isEmpty() }
    }

    @Requires(property = 'spec.never.lookup', value = 'true')
    @Factory
    static class NeverLookup {
        @Bean
        @Singleton
        GraphQLDocumentProviderDecorator never() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                new CompletableFuture<PreparsedDocumentEntry>()
            } as GraphQLDocumentProviderDecorator
        }
    }

    @Requires(property = 'spec.slow.lookup', value = 'true')
    @Factory
    static class SlowLookup {
        @Bean
        @Singleton
        GraphQLDocumentProviderDecorator slow() {
            return { ExecutionInput input, Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next ->
                CompletableFuture.supplyAsync({ input }, CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS))
                        .thenCompose { next.apply(it) }
            } as GraphQLDocumentProviderDecorator
        }
    }

    void "an execution that a mutation starts with its context does not make it a query"() {
        when:
        def result = invoke('mutation { nesting write }')

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']
        new PollingConditions(timeout: 5).eventually { assert CALLS == ['late done', 'write'] }
    }

    void "a late query is cancelled while a customizer still works on its answer"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms', 'spec.slow.wording': true])

        when:
        def pending = invokeAsync('{ forever }').toFuture()

        then:
        new PollingConditions(timeout: 2).eventually { assert CALLS == ['cancelled'] }
        !pending.done

        cleanup:
        pending?.get(10, TimeUnit.SECONDS)
    }

    @Requires(property = 'spec.slow.wording', value = 'true')
    @Singleton
    static class SlowWording implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            sleep(3000)
            errors
        }
    }

    void "a query with an unused file whose document comes late is limited"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms', 'spec.slow.lookup': true])

        when:
        def result = invoke('{ late { child } }', [spare: UNUSED_FILE])

        then:
        result.errors*.extensions.code == ['EXECUTION_TIMEOUT']

        when:
        sleep(1200)

        then:
        !CALLS.contains('child')
    }

    @Requires(property = 'spec.counted', value = 'true')
    @Singleton
    static class CountedOperations extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                      InstrumentationState state) {
            CALLS << 'operation'
            super.beginExecuteOperation(parameters, state)
        }
    }

    void "a blocking cancellation does not hold back the answer on a single thread"() {
        given:
        applicationContext.close()
        startContext(SCHEMA, SPEC, ['micronaut.graphql.tools.execution.response-timeout': '200ms',
                                    'micronaut.graphql.tools.execution.executor'        : 'one-thread',
                                    'spec.one.thread'                                   : true])

        expect:
        invokeAsync('{ stubborn }').toFuture().get(2, TimeUnit.SECONDS).errors*.extensions.code == ['EXECUTION_TIMEOUT']
    }

    void "an operation that carries an uploaded file is not answered early, as the answer would release the file"() {
        when:
        def result = invoke('mutation { later write }', [file: CompletedAttribute.create(FormFieldMetadata.EMPTY, ReadBufferFactory.jdkFactory.copyOf('a', StandardCharsets.UTF_8))])

        then:
        result.errors.isEmpty()
        result.data == [later: 'late', write: 'written']
    }

    void "the time of a root resolver on the thread of the operation is not counted"() {
        when:
        def result = invoke('{ slowRoot }')

        then:
        result.errors.isEmpty()
        result.data.slowRoot == 'done'
    }

    @io.micronaut.graphql.tools.annotation.GraphQLType
    static class Node {
        String getLabel() {
            CALLS << 'label'
            'label'
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        Mono<String> stubborn() {
            Mono.<String> never().doOnCancel { sleep(5000) }
        }

        Mono<String> forever() {
            Mono.<String> never().doOnCancel { CALLS << 'cancelled' }
        }

        CompletionStage<Node> late() {
            after(new Node())
        }

        String slowRoot() {
            sleep(500)
            'done'
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Mutation {
        @Inject
        BeanProvider<GraphQL> graphQL

        CompletionStage<String> nesting(DataFetchingEnvironment environment) {
            def nested = ExecutionInput.newExecutionInput('{ slowRoot }').build()
            environment.graphQlContext.stream().forEach { nested.graphQLContext.put(it.key, it.value) }
            graphQL.get().execute(nested)
            after('late')
        }

        CompletionStage<String> later() {
            after('late')
        }

        String write() {
            CALLS << 'write'
            'written'
        }
    }

    @Requires(property = 'spec.name', value = SPEC)
    @Singleton
    @GraphQLTypeResolver(Node)
    static class NodeFields {
        String child(Node node) {
            CALLS << 'child'
            'child'
        }
    }
}
