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
import graphql.GraphQLContext
import graphql.GraphqlErrorBuilder
import graphql.GraphqlErrorException
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.context.annotation.Value
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MutableHttpResponse
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import reactor.core.publisher.Mono
import spock.lang.Unroll

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The HTTP status of an operation-level failure (a timeout, an executor that rejects the operation), which is 200 until
 * {@code http.execution-timeout-status} or {@code http.execution-rejected-status} is set. The transport adds the media type and keeps a
 * status that is not 200; the end-to-end cases over HTTP are in the {@code HttpTck} check {@code operation-failure-status}.
 */
class OperationFailureStatusSpec extends AbstractSpec {

    static final String SPEC_NAME = 'OperationFailureStatusSpec'
    static final String TIMEOUT_KEY = 'micronaut.graphql.tools.http.execution-timeout-status'
    static final String REJECTED_KEY = 'micronaut.graphql.tools.http.execution-rejected-status'

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  hello: String
  failing: String
  stalled: String
}
"""

    private Map timeout(Map extra = [:]) {
        ['micronaut.graphql.tools.execution.timeout': '300ms'] + extra
    }

    private Map rejecting(Map extra = [:]) {
        ['micronaut.graphql.tools.execution.executor': 'rejecting'] + extra
    }

    private ExecutionResult run(String query, MutableHttpResponse<String> response) {
        Mono.from(applicationContext.getBean(GraphQLInvocation)
                .invoke(new GraphQLInvocationData(query, null, [:]), null, response)).block(INVOKE_TIMEOUT)
    }

    private static MutableHttpResponse<String> response() {
        HttpResponse.<String> status(HttpStatus.OK)
    }

    void "a timeout answers 200 with data of null until a status is configured"() {
        given:
        startContext(SCHEMA, SPEC_NAME, timeout())
        def response = response()

        when:
        def result = run('{ stalled }', response)

        then:
        response.status() == HttpStatus.OK
        result.toSpecification().containsKey('data')
        result.toSpecification().data == null
        result.errors*.extensions*.code == [GraphQLExecutionErrors.EXECUTION_TIMEOUT]
    }

    void "a configured timeout status answers a timeout with that status, one EXECUTION_TIMEOUT error and no data entry"() {
        given:
        startContext(SCHEMA, SPEC_NAME, timeout([(TIMEOUT_KEY): 504]))
        def response = response()

        when:
        def result = run('{ stalled }', response)

        then:
        response.status() == HttpStatus.GATEWAY_TIMEOUT
        !result.toSpecification().containsKey('data')
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
    }

    void "the timeout status is not the status of a rejection, and the other way round"() {
        given:
        startContext(SCHEMA, SPEC_NAME, rejecting([(TIMEOUT_KEY): 504]))
        def response = response()

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.OK
        result.toSpecification().containsKey('data')
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
    }

    void "a rejection answers 200 with data of null until a status is configured"() {
        given:
        startContext(SCHEMA, SPEC_NAME, rejecting())
        def response = response()

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.OK
        result.toSpecification().containsKey('data')
        result.toSpecification().data == null
        result.errors*.extensions*.code == [GraphQLExecutionErrors.EXECUTION_REJECTED]
    }

    void "a configured rejected status answers a rejection with that status, one EXECUTION_REJECTED error and no data entry"() {
        given:
        startContext(SCHEMA, SPEC_NAME, rejecting([(REJECTED_KEY): 503]))
        def response = response()

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.SERVICE_UNAVAILABLE
        !result.toSpecification().containsKey('data')
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
    }

    void "a rejection that the timeout has not claimed answers its own status when execution.timeout is configured too"() {
        given:
        startContext(SCHEMA, SPEC_NAME, rejecting(timeout([(TIMEOUT_KEY): 504, (REJECTED_KEY): 503])))
        def response = response()

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.SERVICE_UNAVAILABLE
        !result.toSpecification().containsKey('data')
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
    }

    void "a rejection that arrives after the timeout claimed the outcome does not set the rejected status"() {
        given: 'an executor that takes longer to reject the operation than the timeout takes to fire'
        startContext(SCHEMA, SPEC_NAME, timeout(['micronaut.graphql.tools.execution.executor': 'lateRejecting',
                                                 (REJECTED_KEY): 503] + timeoutKey))
        def response = response()

        when:
        def result = run('{ hello }', response)

        then: 'the timeout answers, with its own status or with 200, and the status of the rejection is not set'
        response.status() == expected
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        result.toSpecification().containsKey('data') == (expected == HttpStatus.OK)

        where:
        timeoutKey           | expected
        [:]                  | HttpStatus.OK
        [(TIMEOUT_KEY): 504] | HttpStatus.GATEWAY_TIMEOUT
    }

    void "an operation that finishes keeps 200, with its data, whatever is configured"() {
        given:
        startContext(SCHEMA, SPEC_NAME, timeout([(TIMEOUT_KEY): 504, (REJECTED_KEY): 503]))
        def response = response()

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.OK
        result.data == [hello: 'world']
        result.errors.isEmpty()
    }

    void "a result with data and a field error is not an operation-level failure and keeps 200"() {
        given:
        startContext(SCHEMA, SPEC_NAME, timeout([(TIMEOUT_KEY): 504, (REJECTED_KEY): 503]))
        def response = response()

        when:
        def result = run('{ hello failing }', response)

        then:
        response.status() == HttpStatus.OK
        result.data == [hello: 'world', failing: null]
        result.errors*.extensions*.code == ['INTERNAL_ERROR']
    }

    void "an errors customizer that rewrites the error neither changes the status nor brings the data entry back"() {
        given:
        startContext(SCHEMA, SPEC_NAME, timeout([(TIMEOUT_KEY): 504, 'spec.customizer': true]))
        def response = response()

        when:
        def result = run('{ stalled }', response)

        then:
        response.status() == HttpStatus.GATEWAY_TIMEOUT
        !result.toSpecification().containsKey('data')
        result.errors*.message == ['rewritten']
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
    }

    void "a status that is already not 200, such as one that an execution input customizer set, is kept"() {
        given:
        startContext(SCHEMA, SPEC_NAME, rejecting([(REJECTED_KEY): 503]))
        def response = HttpResponse.<String> status(HttpStatus.TOO_MANY_REQUESTS)

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.TOO_MANY_REQUESTS
        result.toSpecification().containsKey('data')
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
    }

    void "a transport without a response, such as a WebSocket connection, gets the same result as before"() {
        given:
        startContext(SCHEMA, SPEC_NAME, rejecting([(REJECTED_KEY): 503]))

        when:
        def result = Mono.from(applicationContext.getBean(GraphQLInvocation)
                .invoke(new GraphQLInvocationData('{ hello }', null, [:]), null, null)).block(INVOKE_TIMEOUT)

        then:
        result.toSpecification().containsKey('data')
        result.toSpecification().data == null
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
    }

    @Unroll
    void "a failure of a #kind contributor is not an operation-level failure: it keeps 200 and data of null whatever is configured"() {
        given:
        startContext(SCHEMA, SPEC_NAME, timeout([(TIMEOUT_KEY): 504, (REJECTED_KEY): 503, ("spec.${kind}-contributor".toString()): mode]))
        def response = response()

        when:
        def result = run('{ hello }', response)

        then:
        response.status() == HttpStatus.OK
        result.toSpecification().containsKey('data')
        result.toSpecification().data == null
        result.errors*.extensions*.code == [code]

        where:
        kind      | mode    | code
        'context' | 'error' | 'REJECTED_BY_CONTRIBUTOR'
        'context' | 'throw' | 'INTERNAL_ERROR'
        'input'   | 'error' | 'REJECTED_BY_CONTRIBUTOR'
        'input'   | 'throw' | 'INTERNAL_ERROR'
        'input'   | 'null'  | 'INTERNAL_ERROR'
    }

    @Unroll
    void "#value is not a status of an operation failure, and the startup fails naming the key"() {
        when:
        startContext(SCHEMA, SPEC_NAME, [(TIMEOUT_KEY): value])
        applicationContext.getBean(GraphQLInvocation)

        then:
        def e = thrown(Exception)
        messages(e).contains(TIMEOUT_KEY)

        where:
        value << [200, 204, 302, 399, 499, 599, 600, 0, -1, 'GATEWAY_TIMEOUT', 'abc', '5o4']
    }

    void "a status that is a client or a server error binds"() {
        when:
        startContext(SCHEMA, SPEC_NAME, [(TIMEOUT_KEY): timeoutStatus, (REJECTED_KEY): rejectedStatus])
        def http = applicationContext.getBean(io.micronaut.graphql.tools.config.GraphQLToolsConfiguration).http

        then:
        http.executionTimeoutStatus == timeoutStatus
        http.executionRejectedStatus == rejectedStatus

        where:
        timeoutStatus | rejectedStatus
        504           | 503
        503           | 429
        408           | 500
        400           | 511
    }

    void "both statuses are unset by default"() {
        given:
        startContext(SCHEMA, SPEC_NAME)

        expect:
        applicationContext.getBean(io.micronaut.graphql.tools.config.GraphQLToolsConfiguration).http.executionTimeoutStatus == null
        applicationContext.getBean(io.micronaut.graphql.tools.config.GraphQLToolsConfiguration).http.executionRejectedStatus == null
    }

    private static String messages(Throwable e) {
        StringBuilder text = new StringBuilder()
        for (Throwable t = e; t != null; t = t.cause) {
            text.append(t.message).append(' ')
        }
        text.toString()
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class RejectingExecutors {
        /** An executor that has been shut down: it rejects every task. */
        @Bean
        @Singleton
        @Named('rejecting')
        ExecutorService rejecting() {
            def executor = Executors.newSingleThreadExecutor()
            executor.shutdown()
            executor
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Factory
    static class LateRejectingExecutors {
        /**
         * An executor that holds the first task for 2 s, well past the 300 ms timeout, on the calling thread, and then
         * rejects it. Every later task is rejected at once, so the work that the timeout submits falls back to the
         * scheduler.
         */
        @Bean
        @Singleton
        @Named('lateRejecting')
        ExecutorService lateRejecting() {
            def first = new AtomicBoolean(true)
            return new AbstractExecutorService() {
                @Override
                void execute(Runnable task) {
                    if (first.compareAndSet(true, false)) {
                        Thread.sleep(2000)
                    }
                    throw new RejectedExecutionException('full')
                }

                @Override
                void shutdown() { }

                @Override
                List<Runnable> shutdownNow() { [] }

                @Override
                boolean isShutdown() { false }

                @Override
                boolean isTerminated() { false }

                @Override
                boolean awaitTermination(long timeout, TimeUnit unit) { false }
            }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.context-contributor')
    static class FailingContextContributor implements GraphQLContextContributor {
        @Value('${spec.context-contributor}')
        String mode

        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            fail(mode)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.input-contributor')
    static class FailingInputContributor implements GraphQLExecutionInputContributor {
        @Value('${spec.input-contributor}')
        String mode

        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            if (mode == 'null') {
                return null
            }
            fail(mode)
            input
        }
    }

    static void fail(String mode) {
        if (mode == 'error') {
            throw GraphqlErrorException.newErrorException().message('no')
                    .extensions([code: 'REJECTED_BY_CONTRIBUTOR']).build()
        }
        throw new IllegalStateException('boom')
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @Requires(property = 'spec.customizer')
    static class Rewriting implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            errors.collect { GraphqlErrorBuilder.newError().message('rewritten').extensions(it.extensions).build() }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        String hello() {
            'world'
        }

        String failing() {
            throw new IllegalStateException('boom')
        }

        /** A stage that never completes, so that only the execution timeout ends the operation. */
        CompletionStage<String> stalled() {
            new CompletableFuture<String>()
        }
    }
}
