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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.GraphQLError
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Order
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.internal.error.LibraryDataFetcherExceptionHandler
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory
import reactor.core.publisher.Mono

import java.util.concurrent.atomic.AtomicInteger

/**
 * The default error handling (#32): the logging of an exception and the final error list. The execution results (hidden messages, mappers,
 * details, constraint violations) are the cases under {@code corpus/error}.
 */
class ErrorHandlingSpec extends AbstractSpec {

    static final String SPEC = 'ErrorHandlingSpec'
    static final AtomicInteger CUSTOMIZER_CALLS = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
schema { query: Query }

type Query {
  ok: String
  boom: String
  notFound(id: Int!): String
}
"""

    void setup() {
        CUSTOMIZER_CALLS.set(0)
    }

    void "an exception without a mapper is logged once at ERROR without a stack trace, and with one when asked"() {
        given:
        ListAppender<ILoggingEvent> appender = capture()
        startContext(SCHEMA, SPEC, config)

        when:
        executeQuery('{ boom }')

        then:
        appender.list.size() == 1
        appender.list[0].level == Level.ERROR
        appender.list[0].formattedMessage.contains('/boom')
        (appender.list[0].throwableProxy != null) == stackTrace

        cleanup:
        logger().detachAppender(appender)

        where:
        config                                               | stackTrace
        [:]                                                  | false
        ['micronaut.graphql.tools.errors.stack-traces': true] | true
    }

    void "a mapped exception is not logged at ERROR"() {
        given:
        ListAppender<ILoggingEvent> appender = capture()
        startContext(SCHEMA, SPEC)

        when:
        executeQuery('{ notFound(id: 1) }')

        then:
        appender.list.findAll { it.level.isGreaterOrEqual(Level.INFO) }.isEmpty()

        cleanup:
        logger().detachAppender(appender)
    }

    void "the customizers of the final error list run in order on a response with errors only"() {
        given:
        startContext(SCHEMA, SPEC + '.customizers')

        when:
        ExecutionResult success = invoke('{ ok }')

        then:
        success.errors.isEmpty()
        CUSTOMIZER_CALLS.get() == 0

        when:
        ExecutionResult failure = invoke('{ boom notFound(id: 3) }')

        then:
        failure.errors.size() == 2
        failure.errors*.extensions*.trace == ['first,second', 'first,second']
        CUSTOMIZER_CALLS.get() == 2

        when: 'a syntax error never reached a resolver and is customized too'
        ExecutionResult syntax = invoke('{ ok ')

        then:
        syntax.errors.size() == 1
        syntax.errors[0].extensions.trace == 'first,second'
    }

    void "a customizer that fails is skipped and the errors stay"() {
        given:
        startContext(SCHEMA, SPEC + '.failing')

        when:
        ExecutionResult result = invoke('{ boom }')

        then:
        result.errors*.message == ['Internal server error']
        result.errors[0].extensions == [code: 'INTERNAL_ERROR']
    }

    void "a customizer that returns an empty list ends the chain and the response has no errors"() {
        given:
        startContext(SCHEMA, SPEC + '.empty')

        when:
        Map body = invoke('{ boom }').toSpecification()

        then:
        !body.containsKey('errors')
        body.data == [boom: null]
        CUSTOMIZER_CALLS.get() == 2
    }

    // the customizers of the final error list belong to the invocation, which the transport calls
    private ExecutionResult invoke(String query) {
        Mono.from(applicationContext.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData(query, null, [:]), null, null)).block()
    }

    private static Logger logger() {
        (Logger) LoggerFactory.getLogger(LibraryDataFetcherExceptionHandler)
    }

    private static ListAppender<ILoggingEvent> capture() {
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        logger().addAppender(appender)
        logger().setLevel(Level.DEBUG)
        appender
    }

    static class NotFoundException extends RuntimeException {
        final int id

        NotFoundException(int id) {
            super('no item ' + id)
            this.id = id
        }
    }

    @Singleton
    @Requires(property = 'spec.name', pattern = 'ErrorHandlingSpec.*')
    @GraphQLRootResolver
    static class Query {

        String ok() { 'fine' }

        String boom() { throw new IllegalStateException('secret detail') }

        String notFound(int id) { throw new NotFoundException(id) }
    }

    @Singleton
    @Order(10)
    @Requires(property = 'spec.name', pattern = 'ErrorHandlingSpec.*')
    static class NotFoundMapper implements GraphQLExceptionMapper<NotFoundException> {
        @Override
        GraphQLError map(NotFoundException exception, GraphQLExceptionContext context) {
            context.newError().message(exception.message).extensions([code: 'NOT_FOUND', id: exception.id] as Map<String, Object>).build()
        }
    }

    @Singleton
    @Order(1)
    @Requires(property = 'spec.name', value = 'ErrorHandlingSpec.customizers')
    static class First implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            CUSTOMIZER_CALLS.incrementAndGet()
            errors.collect { tag(it, 'first') }
        }
    }

    @Singleton
    @Order(2)
    @Requires(property = 'spec.name', value = 'ErrorHandlingSpec.customizers')
    static class Second implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            CUSTOMIZER_CALLS.incrementAndGet()
            errors.collect { tag(it, 'second') }
        }
    }

    @Singleton
    @Order(1)
    @Requires(property = 'spec.name', value = 'ErrorHandlingSpec.empty')
    static class EmptyFirst implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            CUSTOMIZER_CALLS.incrementAndGet()
            errors
        }
    }

    @Singleton
    @Order(2)
    @Requires(property = 'spec.name', value = 'ErrorHandlingSpec.empty')
    static class EmptySecond implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            CUSTOMIZER_CALLS.incrementAndGet()
            []
        }
    }

    @Singleton
    @Order(3)
    @Requires(property = 'spec.name', value = 'ErrorHandlingSpec.empty')
    static class EmptyThird implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            CUSTOMIZER_CALLS.incrementAndGet()
            throw new IllegalStateException('a customizer after an empty list must not be called')
        }
    }

    @Singleton
    @Order(1)
    @Requires(property = 'spec.name', value = 'ErrorHandlingSpec.failing')
    static class Failing implements GraphQLErrorsCustomizer {
        @Override
        List<GraphQLError> customize(List<GraphQLError> errors) {
            throw new IllegalStateException('customizer bug')
        }
    }

    static GraphQLError tag(GraphQLError error, String name) {
        Map<String, Object> extensions = new LinkedHashMap<>(error.extensions ?: [:])
        extensions.put('trace', extensions.containsKey('trace') ? extensions.get('trace') + ',' + name : name)
        graphql.GraphqlErrorBuilder.newError().message(error.message).path(error.path).locations(error.locations)
                .extensions(extensions).build()
    }
}
