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
package io.micronaut.graphql.tools.opentelemetry

import graphql.ExecutionResult
import graphql.execution.instrumentation.InstrumentationContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.inject.qualifiers.Qualifiers
import io.opentelemetry.api.trace.Span
import reactor.core.publisher.Mono
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import graphql.schema.FieldCoordinates
import graphql.schema.GraphQLSchema
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.ConfigurationException
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.SpanKind
import io.opentelemetry.api.trace.StatusCode
import io.opentelemetry.sdk.trace.data.SpanData
import jakarta.inject.Singleton

class TracingSpec extends AbstractOpenTelemetrySpec {

    static final String FIELDS = 'micronaut.graphql.tools.tracing.fields'
    static final String ADD_NAME = 'micronaut.graphql.tools.tracing.add-operation-name-to-span-name'

    static String attribute(SpanData span, String key) {
        span.attributes.get(AttributeKey.stringKey(key))
    }

    void "a request is one span named after the operation type, with the semantic-convention attributes"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query Hello { hello }')

        then:
        hasBean('RequestSpanObserver')
        finished().size() == 1
        def span = finished()[0]
        span.name == 'query'
        span.kind == SpanKind.INTERNAL
        span.instrumentationScopeInfo.name == 'io.micronaut.graphql.tools'
        attribute(span, 'graphql.operation.name') == 'Hello'
        attribute(span, 'graphql.operation.type') == 'query'
    }

    void "an operation name of more than 256 characters is cut in the span"() {
        given:
        start('OpenTelemetryTracing', [(ADD_NAME): true])

        when:
        run("query ${'n' * 300} { hello }")

        then:
        def span = finished()[0]
        attribute(span, 'graphql.operation.name') == 'n' * 256
        span.name == 'query ' + 'n' * 256
    }

    void "an unknown operation name of more than 256 characters is cut wherever the span holds it"() {
        given:
        start('OpenTelemetryTracing', [(ADD_NAME): true])

        when:
        try {
            run('query Known { hello }', 'n' * 300)
        } catch (RuntimeException ignored) {
            // graphql-java can throw for an unknown operation name; the span is what is checked
        }

        then:
        def span = finished()[0]
        def written = [span.name, String.valueOf(span.status.description)] + span.attributes.asMap().values() +
                span.events.collectMany { it.attributes.asMap().values() }
        written.any { it.toString().contains('n' * 256) }
        written.every { !it.toString().contains('n' * 257) }
    }

    void "a failure of the application keeps its type and cause in the span of a long operation name"() {
        given:
        start('OpenTelemetryTracing', ['test.failing-instrumentation': true])
        def name = 'n' * 300

        when:
        // on a thread of its own: an execution that fails this early can leave its span current on the thread
        Thread.start {
            try {
                run("query $name { hello }", name)
            } catch (RuntimeException ignored) {
                // the failure of the execution; the span is what is checked
            }
        }.join()

        then:
        def event = finished()[0].events.find { it.name == 'exception' }
        event.attributes.get(AttributeKey.stringKey('exception.type')) == ApplicationFailure.canonicalName
        event.attributes.get(AttributeKey.stringKey('exception.stacktrace')).contains('the root cause')
    }

    static class ApplicationFailure extends RuntimeException {
        ApplicationFailure(String message, Throwable cause) {
            super(message, cause)
        }
    }

    @Requires(property = 'test.failing-instrumentation')
    @Singleton
    static class FailingInstrumentation extends SimplePerformantInstrumentation {
        @Override
        InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                      InstrumentationState state) {
            String name = parameters.executionContext.operationDefinition.name
            throw new ApplicationFailure('failed in ' + name, new IOException('the root cause'))
        }
    }

    void "an Error from a resolver leaves no span current on the thread that ran the operation"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.executor': 'tracing-single'])
        def executor = context.getBean(ExecutorService, Qualifiers.byName('tracing-single'))

        when:
        try {
            Mono.from(context.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData('query Q { outOfMemory }', null, [:]), null, null))
                    .block(Duration.ofSeconds(10))
        } catch (Throwable ignored) {
            // the Error reaches the caller, or the request is answered; the thread is what is checked
        }

        then:
        !executor.submit({ Span.current().spanContext.valid } as Callable).get(10, TimeUnit.SECONDS)
    }

    void "the span of an operation that execution.timeout ends while its resolver #kind ends once, with an error, at the timeout"() {
        given:
        OpenTelemetryFixtures.Query.release = new CountDownLatch(1)
        OpenTelemetryFixtures.Query.returned = new CountDownLatch(1)
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.executor': 'io', 'micronaut.graphql.tools.execution.timeout': '300ms'])

        when:
        def result = run("query Slow { $field }", 'Slow')

        then: 'the resolver is still held or pending, and the span has ended'
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        finished()*.status*.statusCode == [StatusCode.ERROR]
        attribute(finished()[0], 'graphql.operation.name') == 'Slow'

        when: 'the resolver returns afterwards'
        OpenTelemetryFixtures.Query.release.countDown()
        if (field == 'held') {
            assert OpenTelemetryFixtures.Query.returned.await(10, TimeUnit.SECONDS)
            sleep(500)
        }

        then: 'the span stays the only one'
        finished().size() == 1

        where:
        field     | kind
        'held'    | 'blocks'
        'pending' | 'returns a future'
    }

    void "an Error from a resolver after the timeout leaves no span current on the thread that ran the operation"() {
        given: 'two threads: one runs the operation, the other answers the timeout'
        OpenTelemetryFixtures.Query.release = new CountDownLatch(1)
        start('OpenTelemetryTracing', ['micronaut.executors.two.type': 'fixed', 'micronaut.executors.two.n-threads': 2,
                             'micronaut.graphql.tools.execution.executor': 'two', 'micronaut.graphql.tools.execution.timeout': '300ms'])
        def executor = context.getBean(ExecutorService, Qualifiers.byName('two'))

        when:
        def result = run('query Slow { heldThenOutOfMemory }', 'Slow')
        OpenTelemetryFixtures.Query.release.countDown()

        and: 'a task on each of the two threads, which waits for the other one'
        def both = new CyclicBarrier(2)
        def current = (1..2).collect {
            executor.submit({ both.await(10, TimeUnit.SECONDS); Span.current().spanContext.valid } as Callable)
        }*.get(20, TimeUnit.SECONDS)

        then:
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        current == [false, false]
        finished().size() == 1
    }

    void "an operation whose resolver runs another one with a copy of its context has its span ended, with a timeout"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.timeout': '10s'])

        when:
        def result = run('query Outer { nested }', 'Outer')

        then:
        result.data == [nested: 'ran']
        finished().collect { attribute(it, 'graphql.operation.name') }.sort() == ['Inner', 'Outer']
    }

    void "an operation that execution.timeout ends while it waits for a thread is recorded once, as an error"() {
        given: 'the only thread of the executor is taken'
        start('OpenTelemetryTracing', ['micronaut.executors.one.type': 'fixed', 'micronaut.executors.one.n-threads': 1,
                             'micronaut.graphql.tools.execution.executor': 'one', 'micronaut.graphql.tools.execution.timeout': '200ms'])
        def free = new CountDownLatch(1)
        context.getBean(ExecutorService, Qualifiers.byName('one')).execute { free.await(30, TimeUnit.SECONDS) }

        when: 'the thread is free again only after the timeout'
        def answer = CompletableFuture.supplyAsync { run('query Queued { hello }', 'Queued') }
        sleep(600)
        free.countDown()
        def result = answer.get(10, TimeUnit.SECONDS)

        then:
        result.errors*.extensions*.code == ['EXECUTION_TIMEOUT']
        finished()*.status*.statusCode == [StatusCode.ERROR]
        attribute(finished()[0], 'graphql.operation.name') == 'Queued'
    }

    void "an anonymous operation has the type attribute and no name attribute"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('{ hello }')

        then:
        def span = finished()[0]
        span.name == 'query'
        attribute(span, 'graphql.operation.type') == 'query'
        attribute(span, 'graphql.operation.name') == null
    }

    void "the operation name is part of the span name only when the key asks for it"() {
        given:
        start('OpenTelemetryTracing', [(ADD_NAME): true])

        when:
        run('query Hello { hello }')
        run('{ hello }')

        then:
        finished()*.name.sort() == ['query', 'query Hello']
    }

    void "a request that never reaches an operation is a span named GraphQL Operation with an error status"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query Invalid { nothing }')

        then:
        def span = finished()[0]
        span.name == 'GraphQL Operation'
        span.status.statusCode == StatusCode.ERROR
        span.events*.name == ['exception']
        attribute(span, 'graphql.operation.type') == null
    }

    void "a request that the executor rejects is a span with an error status"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.executor': 'tracing-rejecting'])

        when:
        def result = run('query Refused { hello }', 'Refused')

        then:
        result.errors*.extensions*.code == ['EXECUTION_REJECTED']
        finished().size() == 1
        def span = finished()[0]
        span.name == 'GraphQL Operation'
        span.status.statusCode == StatusCode.ERROR
        attribute(span, 'graphql.operation.name') == 'Refused'
        attribute(span, 'graphql.operation.type') == null
    }

    void "a result with an error marks the span and records one exception event for each error"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query Broken { broken }')

        then:
        def span = finished()[0]
        span.status.statusCode == StatusCode.ERROR
        span.events*.name == ['exception']
        span.events[0].attributes.get(AttributeKey.stringKey('exception.message')) != null
        span.events[0].attributes.get(AttributeKey.stringKey('exception.type')) != null
    }

    void "selected fields get spans that are children of the request span, and property reads get none"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.*', 'Book.*']])

        when:
        def result = run('query Both { hello book { title } }')

        then:
        result.errors.isEmpty()
        def request = finished().find { it.name == 'query' }
        def names = finished()*.name
        names.sort() == ['Query.book', 'Query.hello', 'query']
        finished().findAll { it.name != 'query' }.every {
            it.parentSpanId == request.spanId && it.traceId == request.traceId
        }
        !names.contains('Book.title')
    }

    void "a field span has the OpenTelemetry field attributes"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.hello']])

        when:
        run('{ hello }')

        then:
        def field = finished().find { it.name == 'Query.hello' }
        attribute(field, 'graphql.field.name') == 'hello'
        attribute(field, 'graphql.field.path') == '/hello'
        attribute(field, 'graphql.field.parent') == null
        field.kind == SpanKind.INTERNAL
        field.instrumentationScopeInfo.name == 'io.micronaut.graphql.tools'
    }

    void "a field that is not selected keeps the fetcher the library bound, gets no span and no instrumenter call"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.hello']])
        GraphQLSchema schema = context.getBean(GraphQLSchema)
        def fetcher = { String type, String field ->
            schema.codeRegistry.getDataFetcher(FieldCoordinates.coordinates(type, field), schema.getObjectType(type).getFieldDefinition(field))
        }
        def before = startedSpans.get()

        when:
        run('query Q { book { title } }')

        then:
        fetcher('Query', 'hello').getClass().simpleName == 'FieldSpanFetcher'
        fetcher('Query', 'book').getClass().simpleName != 'FieldSpanFetcher'
        fetcher('Book', 'title').getClass().simpleName != 'FieldSpanFetcher'
        startedSpans.get() - before == 1
        finished()*.name == ['query']
    }

    void "a selected field makes one instrumenter call, and the request one"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.hello']])
        def before = startedSpans.get()

        when:
        run('query Q { hello book { title } }')

        then:
        startedSpans.get() - before == 2
    }

    void "a property read named explicitly is not wrapped"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Book.title']])
        GraphQLSchema schema = context.getBean(GraphQLSchema)

        when:
        def fetcher = schema.codeRegistry.getDataFetcher(FieldCoordinates.coordinates('Book', 'title'),
                schema.getObjectType('Book').getFieldDefinition('title'))
        run('query Q { book { title } }')

        then:
        fetcher.getClass().simpleName != 'FieldSpanFetcher'
        finished()*.name == ['query']
    }

    void "with no field selected the library's schema is untouched and only the request has a span"() {
        given:
        start('OpenTelemetryTracing')
        GraphQLSchema schema = context.getBean(GraphQLSchema)

        when:
        run('query Q { hello book { title } }')

        then:
        schema.getObjectType('Query').fieldDefinitions.every {
            schema.codeRegistry.getDataFetcher(FieldCoordinates.coordinates('Query', it.name), it)
                    .getClass().simpleName != 'FieldSpanFetcher'
        }
        finished().size() == 1
        startedSpans.get() == 1
    }

    void "a failing field span records the error"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.broken']])

        when:
        run('query Broken { broken }')

        then:
        def field = finished().find { it.name == 'Query.broken' }
        field.status.statusCode == StatusCode.ERROR
        field.events*.name.contains('exception')
    }

    void "an async selected field ends its span when the value arrives"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.later']])

        when:
        def result = run('query Later { later { title } }')

        then:
        result.data == [later: [title: 'L']]
        finished()*.name.sort() == ['Query.later', 'query']
    }

    void "a field of the subscription type is never traced, even when the selection names it"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Subscription.*', 'Query.hello']])
        GraphQLSchema schema = context.getBean(GraphQLSchema)

        when:
        def result = run('subscription S { ticks }')

        then:
        result.errors.isEmpty()
        result.data instanceof org.reactivestreams.Publisher
        schema.codeRegistry.getDataFetcher(FieldCoordinates.coordinates('Subscription', 'ticks'),
                schema.getObjectType('Subscription').getFieldDefinition('ticks')).getClass().simpleName != 'FieldSpanFetcher'
        finished()*.name == ['subscription']
        startedSpans.get() == 1
    }

    void "the request span is current in the propagated context: a @NewSpan resolver is its child"() {
        given:
        start('OpenTelemetryTracing')

        when:
        def result = run('query T { traced }')

        then:
        result.data == [traced: 'traced']
        def request = finished().find { it.name == 'query' }
        def child = finished().find { it.name.endsWith('#resolver.work') }
        child.parentSpanId == request.spanId
        child.traceId == request.traceId
    }

    void "@SpanTag puts the argument on the span of a resolver"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query T { tagged(value: "x") }')

        then:
        attribute(finished().find { it.name.endsWith('#resolver.tagged') }, 'value') == 'x'
    }

    void "a @NewSpan resolver under a selected field is a child of the field span"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.traced']])

        when:
        run('query T { traced }')

        then:
        def request = finished().find { it.name == 'query' }
        def field = finished().find { it.name == 'Query.traced' }
        def child = finished().find { it.name.endsWith('#resolver.work') }
        field.parentSpanId == request.spanId
        child.parentSpanId == field.spanId
    }

    void "a @NewSpan resolver on an @ExecuteOn field under a selected field is a child of the field span"() {
        given:
        start('OpenTelemetryTracing', [(FIELDS): ['Query.tracedOnExecutor']])

        when:
        def result = run('query T { tracedOnExecutor }')

        then:
        result.data == [tracedOnExecutor: 'hopped']
        def request = finished().find { it.name == 'query' }
        def field = finished().find { it.name == 'Query.tracedOnExecutor' }
        def child = finished().find { it.name.endsWith('#resolver.hopped') }
        field.parentSpanId == request.spanId
        child.parentSpanId == field.spanId
    }

    void "a @NewSpan resolver on an @ExecuteOn field that is not selected is a child of the request span"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query T { tracedOnExecutor }')

        then:
        def request = finished().find { it.name == 'query' }
        finished().find { it.name.endsWith('#resolver.hopped') }.parentSpanId == request.spanId
    }

    void "a batch loader that runs after the resolver returned still sees the request span"() {
        given:
        start('OpenTelemetryTracing')

        when:
        def result = run('query L { loaded }')

        then:
        result.data == [loaded: 'title-a']
        def request = finished().find { it.name == 'query' }
        finished().find { it.name.endsWith('#loader.batch') }.parentSpanId == request.spanId
    }

    void "a batch span named after the loader is a child of the request span and the parent of the spans inside the batch"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('query L { loaded }')

        then:
        result.data == [loaded: 'title-a']
        def request = finished().find { it.name == 'query' }
        def batch = finished().find { it.name == 'titles' }
        batch.parentSpanId == request.spanId
        finished().find { it.name.endsWith('#loader.batch') }.parentSpanId == batch.spanId
    }

    void "a batch span records the failure of an asynchronous batch as the cause, not as a CompletionException"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        run('query L { loadedFailing }')

        then:
        def batch = finished().find { it.name == 'failingTitles' }
        batch.status.statusCode == io.opentelemetry.api.trace.StatusCode.ERROR
        def event = batch.events.find { it.name == 'exception' }
        event.attributes.get(io.opentelemetry.api.common.AttributeKey.stringKey('exception.type')) == 'java.lang.IllegalStateException'
    }

    void "a batch span records the failure of a synchronously throwing batch function"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('query L { loadedBroken }')

        then:
        result.errors.size() == 1
        def batch = finished().find { it.name == 'brokenTitles' }
        batch.status.statusCode == io.opentelemetry.api.trace.StatusCode.ERROR
        def event = batch.events.find { it.name == 'exception' }
        event.attributes.get(io.opentelemetry.api.common.AttributeKey.stringKey('exception.type')) == 'java.lang.IllegalStateException'
        event.attributes.get(io.opentelemetry.api.common.AttributeKey.stringKey('exception.message')) == 'batch threw on purpose'
    }

    void "a loader used by a subscription records one batch span per event when the timing is on"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.execution.data-loader-timing': true])

        when:
        def result = run('subscription Events { events { title } }')
        def events = reactor.core.publisher.Flux.from(result.<org.reactivestreams.Publisher<graphql.ExecutionResult>> getData()).collectList().block()

        then:
        events.size() == 2
        events.every { it.errors.isEmpty() }
        events*.data*.events*.title == [['title-e0'], ['title-e1']]
        finished().findAll { it.name == 'titles' }.size() == 2
        finished().findAll { it.name == 'titles' }.every { it.status.statusCode != io.opentelemetry.api.trace.StatusCode.ERROR }
    }

    void "no batch span exists when the timing is off"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query L { loaded }')

        then:
        finished().find { it.name == 'titles' } == null
    }

    void "the thread has no span of the request left when the operation returned"() {
        given:
        start('OpenTelemetryTracing')

        when:
        run('query T { traced }')

        then:
        !io.opentelemetry.api.trace.Span.current().spanContext.valid
        !io.micronaut.core.propagation.PropagatedContext.exists()
    }

    void "a selection that names nothing fails the startup"() {
        when:
        start('OpenTelemetryTracing', [(FIELDS): selection])
        context.getBean(GraphQLSchema)

        then:
        def e = thrown(Exception)
        def cause = e
        while (cause != null && !(cause instanceof ConfigurationException)) {
            cause = cause.cause
        }
        cause != null
        cause.message.contains(FIELDS)
        cause.message.contains(selection[0])

        where:
        selection << [['Nothing.field'], ['Query.nothing'], ['Query']]
    }

    void "tracing can be turned off"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.graphql.tools.tracing.enabled': false, (FIELDS): ['Query.hello']])

        when:
        run('query Hello { hello }')

        then:
        !hasBean('RequestSpanObserver')
        !hasBean('FieldSpanDecorator')
        finished().isEmpty()
    }

    void "micronaut.otel.enabled=false removes the tracing beans"() {
        given:
        start('OpenTelemetryTracing', ['micronaut.otel.enabled': false, (FIELDS): ['Query.hello']])

        when:
        run('query Hello { hello }')

        then:
        !hasBean('RequestSpanObserver')
        !hasBean('FieldSpanDecorator')
        finished().isEmpty()
    }

}
