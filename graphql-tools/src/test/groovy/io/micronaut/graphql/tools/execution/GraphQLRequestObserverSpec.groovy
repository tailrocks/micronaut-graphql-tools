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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQLContext
import graphql.GraphqlErrorException
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Nullable
import io.micronaut.core.annotation.Order
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.internal.execution.ExecutionState
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory
import reactor.core.publisher.Mono

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** The public request observer: an application bean is called for every request, with what the request knows at each step. */
class GraphQLRequestObserverSpec extends AbstractSpec {

    static final String SPEC = 'GraphQLRequestObserverSpec'
    static final String WITH_OBSERVERS = 'GraphQLRequestObserverSpecObserved'
    static final String THROWS_IN = 'GraphQLRequestObserverSpecThrowsIn'
    static final String INPUT_CONTRIBUTOR = 'GraphQLRequestObserverSpecInputContributor'

    static final String CUSTOMIZER = 'GraphQLRequestObserverSpecCustomizer'

    static final List<String> CALLS = Collections.synchronizedList([])
    static volatile GraphQLContext ENDED

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
  mutation: Mutation
}

type Query {
  hello: String
}

type Mutation {
  touch: String
}
"""

    void setup() {
        CALLS.clear()
        ENDED = null
    }

    void "an application observer sees start, operationStarted, dispatched and end of a request, with its token"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true])

        when:
        def result = invoke('query Greet { hello }', [:], 'Greet')

        then:
        result.errors.isEmpty()
        CALLS.findAll { it.startsWith('first ') } == [
                'first start',
                'first operationStarted token=first-token name=Greet type=query',
                'first dispatched token=first-token',
                'first end token=first-token name=Greet type=query result=world failure=none',
        ]
    }

    void "the type of a mutation, and an anonymous operation without a name"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true])

        when:
        invoke('mutation { touch }')

        then:
        CALLS.findAll { it.startsWith('first operationStarted') } == ['first operationStarted token=first-token name=null type=mutation']
        CALLS.findAll { it.startsWith('first end') } == ['first end token=first-token name=null type=mutation result=touched failure=none']
    }

    void "a request that never reaches an operation ends with no type and the errors of its result"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true])

        when:
        def result = invoke('query Invalid { nothing }')

        then:
        !result.errors.isEmpty()
        CALLS.findAll { it.startsWith('first ') } == [
                'first start',
                'first end token=first-token name=null type=null result=errors failure=none',
        ]
    }

    void "every observer bean is called with its own token"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true])

        when:
        invoke('query Greet { hello }', [:], 'Greet')

        then:
        CALLS.findAll { it.startsWith('second ') } == [
                'second start',
                'second operationStarted token=second-token name=Greet type=query',
                'second dispatched token=second-token',
                'second end token=second-token name=Greet type=query result=world failure=none',
        ]
        CALLS.indexOf('first start') < CALLS.indexOf('second start')
    }

    void "without an observer bean the request runs and nothing observes it"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = invoke('query Greet { hello }', [:], 'Greet')

        then:
        result.data.hello == 'world'
        CALLS.isEmpty()
    }

    void "an observer that throws in #phase fails nothing and the observers around it still see their whole request"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true, (THROWS_IN): phase])

        when:
        def result = invoke('query Greet { hello }', [:], 'Greet')

        then:
        result.errors.isEmpty()
        result.<Map<String, Object>> getData() == [hello: 'world']
        ['first', 'second'].every { label ->
            CALLS.findAll { it.startsWith(label + ' ') }*.split(' ')*.getAt(1) == ['start', 'operationStarted', 'dispatched', 'end']
        }
        CALLS.findAll { it.startsWith('thrower ') }*.split(' ')*.getAt(1) == thrower
        CALLS.indexOf('second dispatched token=second-token') < CALLS.indexOf('first dispatched token=first-token')

        where:
        phase              || thrower
        'start'            || ['start']
        'operationStarted' || ['start', 'operationStarted', 'dispatched', 'end']
        'dispatched'       || ['start', 'operationStarted', 'dispatched', 'end']
        'end'              || ['start', 'operationStarted', 'dispatched', 'end']
    }

    void "an observer that fails on every request logs its stack trace once, then one line for each failure"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true, (THROWS_IN): 'end'])
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = LoggerFactory.getLogger('io.micronaut.graphql.tools.internal.observer.ObserverInstrumentation') as Logger
        logger.addAppender(appender)

        when:
        invoke('query Greet { hello }', [:], 'Greet')
        invoke('query Greet { hello }', [:], 'Greet')
        invoke('query Greet { hello }', [:], 'Greet')

        then:
        def warnings = appender.list.findAll { it.level == Level.WARN }
        warnings.size() == 3
        warnings.count { it.throwableProxy != null } == 1
        warnings.every { it.formattedMessage.contains('threw in end') }

        cleanup:
        logger?.detachAppender(appender)
    }

    void "a request whose input contributor returns a fresh input is observed, and the observer reads the context of the executed input"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true, (INPUT_CONTRIBUTOR): 'fresh'])

        when:
        def result = invoke('query Greet { hello }', [:], 'Greet')

        then:
        result.errors.isEmpty()
        CALLS.findAll { it.startsWith('first ') } == [
                'first start marker=fresh',
                'first operationStarted token=first-token name=Greet type=query',
                'first dispatched token=first-token',
                'first end token=first-token name=Greet type=query result=world failure=none',
        ]
    }

    void "a request that an input contributor rejects never reaches graphql-java, so no observer is called, as for a context contributor"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true, (INPUT_CONTRIBUTOR): 'reject'])

        when:
        def result = invoke('query Greet { hello }', [:], 'Greet')

        then:
        result.errors*.message == ['not allowed']
        CALLS.isEmpty()
    }

    void "an operation that the executor rejects #path starts and ends with the rejection and no type"() {
        given:
        startContext(SCHEMA, SPEC, [(WITH_OBSERVERS): true, 'micronaut.graphql.tools.execution.executor': 'observer-rejecting'] + config)

        when:
        def result = invoke('query Greet { hello }', [:], 'Greet')

        then:
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
        CALLS == [
                'first start',
                'second start',
                'first end token=first-token name=Greet type=null result=errors failure=none',
                'second end token=second-token name=Greet type=null result=errors failure=none',
        ]
        ExecutionState.of(ENDED).executionInput.operationName == 'Greet'

        where:
        path                  | config
        'before it starts'    | [:]
        'after a customizer'  | [(CUSTOMIZER): true]
    }

    static String describe(@Nullable ExecutionResult result, @Nullable Throwable failure) {
        String outcome = result == null ? 'none' : !result.errors.isEmpty() ? 'errors' : result.<Map<String, Object>> getData().values().first()
        "result=$outcome failure=${failure == null ? 'none' : failure.class.simpleName}"
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Factory
    static class RejectingExecutor {
        @Bean
        @Singleton
        @Named('observer-rejecting')
        ExecutorService rejecting() {
            def executor = Executors.newSingleThreadExecutor()
            executor.shutdown()
            executor
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Requires(property = CUSTOMIZER)
    @Singleton
    static class Customizer implements GraphQLExecutionInputCustomizer {
        @Override
        Publisher<ExecutionInput> customize(ExecutionInput input, HttpRequest request, MutableHttpResponse<String> response) {
            Mono.just(input)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Singleton
    @GraphQLRootResolver
    static class Resolver {
        String hello() {
            'world'
        }

        String touch() {
            'touched'
        }
    }

    abstract static class Recording implements GraphQLRequestObserver {
        abstract String label()

        @Override
        Object start(GraphQLContext context) {
            Object marker = context.get('observerSpecMarker')
            CALLS << (label() + ' start' + (marker == null ? '' : ' marker=' + marker))
            label() + '-token'
        }

        @Override
        void operationStarted(Object token, GraphQLContext context, @Nullable String operationName, String operationType) {
            CALLS << "${label()} operationStarted token=$token name=$operationName type=$operationType".toString()
        }

        @Override
        void dispatched(Object token) {
            CALLS << "${label()} dispatched token=$token".toString()
        }

        @Override
        void end(Object token, @Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                 @Nullable Throwable failure, GraphQLContext context) {
            ENDED = context
            CALLS << "${label()} end token=$token name=$operationName type=$operationType ${describe(result, failure)}".toString()
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Requires(property = WITH_OBSERVERS)
    @Singleton
    @Order(1)
    static class First extends Recording {
        String label() { 'first' }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Requires(property = WITH_OBSERVERS)
    @Singleton
    @Order(3)
    static class Second extends Recording {
        String label() { 'second' }
    }

    /** Sits between the other two and throws in the step that the property names, after it recorded the call. */
    @Requires(property = 'spec.name', pattern = SPEC)
    @Requires(property = THROWS_IN)
    @Singleton
    @Order(2)
    static class Thrower extends Recording {
        private final String phase

        Thrower(@Property(name = THROWS_IN) String phase) {
            this.phase = phase
        }

        String label() { 'thrower' }

        private void failIn(String step) {
            if (phase == step) {
                throw new IllegalStateException('observer failed in ' + step)
            }
        }

        @Override
        Object start(GraphQLContext context) {
            def token = super.start(context)
            failIn('start')
            token
        }

        @Override
        void operationStarted(Object token, GraphQLContext context, @Nullable String operationName, String operationType) {
            super.operationStarted(token, context, operationName, operationType)
            failIn('operationStarted')
        }

        @Override
        void dispatched(Object token) {
            super.dispatched(token)
            failIn('dispatched')
        }

        @Override
        void end(Object token, @Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                 @Nullable Throwable failure, GraphQLContext context) {
            super.end(token, operationName, operationType, result, failure, context)
            failIn('end')
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC)
    @Requires(property = INPUT_CONTRIBUTOR)
    @Singleton
    static class InputContributor implements GraphQLExecutionInputContributor {
        private final String mode

        InputContributor(@Property(name = INPUT_CONTRIBUTOR) String mode) {
            this.mode = mode
        }

        @Override
        ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
            if (mode == 'reject') {
                throw GraphqlErrorException.newErrorException().message('not allowed').build()
            }
            ExecutionInput.newExecutionInput().query(input.query).operationName(input.operationName).variables(input.variables)
                    .graphQLContext([observerSpecMarker: 'fresh']).build()
        }
    }

}
