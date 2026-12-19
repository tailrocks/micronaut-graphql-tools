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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.GraphQLContext
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.AttributesBuilder
import io.opentelemetry.context.Context
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor
import io.opentelemetry.sdk.trace.data.SpanData
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

/** The span extension points: attribute extractor beans and a span name extractor bean, with the defaults untouched when there is none. */
class SpanExtensionsSpec extends AbstractOpenTelemetrySpec {

    static final String ATTRIBUTES = 'OpenTelemetryExtensionsAttributes'
    static final String NAMED = 'OpenTelemetryExtensionsNamed'
    static final String NAME_THROWS = 'OpenTelemetryExtensionsNameThrows'
    static final String NAME_NULL = 'OpenTelemetryExtensionsNameNull'
    static final String NAME_BLANK = 'OpenTelemetryExtensionsNameBlank'
    static final String START_THROWS = 'OpenTelemetryExtensionsStartThrows'
    static final String END_THROWS = 'OpenTelemetryExtensionsEndThrows'

    ListAppender<ILoggingEvent> appender

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        (LoggerFactory.getLogger('io.micronaut.graphql.tools.opentelemetry.internal') as Logger).addAppender(appender)
    }

    void cleanup() {
        (LoggerFactory.getLogger('io.micronaut.graphql.tools.opentelemetry.internal') as Logger).detachAppender(appender)
    }

    static String attribute(SpanData span, String key) {
        span.attributes.get(AttributeKey.stringKey(key))
    }

    void "an attribute extractor bean adds attributes to the request span, from the request and the result"() {
        given:
        start(ATTRIBUTES)

        when:
        run('query Hello { hello }', 'Hello')

        then:
        finished().size() == 1
        def span = finished()[0]
        span.name == 'query'
        attribute(span, 'app.tenant') == 'acme'
        attribute(span, 'app.operation') == 'query Hello'
        attribute(span, 'app.errors') == '0'
        attribute(span, 'graphql.operation.name') == 'Hello'
        attribute(span, 'graphql.operation.type') == 'query'
    }

    void "every attribute extractor bean is called, and the result carries the errors of a failed request"() {
        given:
        start(ATTRIBUTES)

        when:
        run('query Broken { broken }')

        then:
        def span = finished()[0]
        attribute(span, 'app.errors') == '1'
        attribute(span, 'app.second') == 'yes'
    }

    void "a span name extractor bean replaces the name once the operation is known"() {
        given:
        start(NAMED)

        when:
        run('query Hello { hello }', 'Hello')
        run('{ hello }')

        then:
        finished()*.name.sort() == ['graphql query Hello', 'graphql query anonymous']
    }

    void "a request that fails before its operation is known keeps the default name with a name extractor bean"() {
        given:
        start(NAMED)

        when:
        run('query Invalid { nothing }')

        then:
        finished()*.name == ['GraphQL Operation']
    }

    void "a span name extractor that #behavior keeps the request answering, the default span name and the field spans under it"() {
        given:
        start(spec, [(TracingSpec.FIELDS): ['Query.*']])

        when:
        def result = run('query Both { hello book { title } }', 'Both')

        then:
        result.errors.isEmpty()
        def request = finished().find { it.name == 'query' }
        request != null
        finished()*.name.sort() == ['Query.book', 'Query.hello', 'query']
        finished().findAll { it.name != 'query' }.every {
            it.parentSpanId == request.spanId && it.traceId == request.traceId
        }

        where:
        behavior                | spec
        'throws'                | NAME_THROWS
        'returns null'          | NAME_NULL
        'returns a blank name'  | NAME_BLANK
    }

    void "a span name extractor that throws logs its stack trace once, then one line for each request"() {
        given:
        start(NAME_THROWS)

        when:
        run('{ hello }')
        run('{ hello }')

        then:
        def warnings = appender.list.findAll { it.level == Level.WARN }
        warnings.size() == 2
        warnings.count { it.throwableProxy != null } == 1
        warnings.every { it.formattedMessage.contains(AppSpanNameThrows.name) }
    }

    void "an attributes extractor that throws in #phase still gives an ended, exported span with the built-in attributes"() {
        given:
        start(spec)

        when:
        def result = run('query Hello { hello }', 'Hello')

        then:
        result.errors.isEmpty()
        finished().size() == 1
        def span = finished()[0]
        span.hasEnded()
        attribute(span, 'graphql.operation.name') == 'Hello'
        attribute(span, 'graphql.operation.type') == 'query'
        attribute(span, 'app.after') == expected

        where:
        phase     | spec         | expected
        'onStart' | START_THROWS | 'yes'
        'onEnd'   | END_THROWS   | null
    }

    void "an attributes extractor that throws logs its stack trace once, then one line for each request"() {
        given:
        start(START_THROWS)

        when:
        run('{ hello }')
        run('{ hello }')

        then:
        finished().size() == 2
        def warnings = appender.list.findAll { it.level == Level.WARN }
        warnings.size() == 2
        warnings.count { it.throwableProxy != null } == 1
    }

    void "without beans the span has the default name and exactly the semantic-convention attributes"() {
        given:
        start('OpenTelemetryExtensionsNone', [(TracingSpec.ADD_NAME): true])

        when:
        run('query Hello { hello }', 'Hello')

        then:
        def span = finished()[0]
        span.name == 'query Hello'
        span.attributes.asMap().keySet()*.key.sort() == ['graphql.operation.name', 'graphql.operation.type']
    }

    @Requires(property = 'spec.name', pattern = 'OpenTelemetryExtensions.*')
    @Singleton
    static class TenantContext implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            context.put('tenant', 'acme')
        }
    }

    @Requires(property = 'spec.name', value = ATTRIBUTES)
    @Singleton
    static class AppAttributes implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {
        @Override
        void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
            attributes.put('app.tenant', request.context.<String> get('tenant'))
        }

        @Override
        void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request, @Nullable ExecutionResult result,
                   @Nullable Throwable error) {
            attributes.put('app.operation', request.operationType + ' ' + request.operationName)
            attributes.put('app.errors', String.valueOf(result.errors.size()))
        }
    }

    @Requires(property = 'spec.name', value = ATTRIBUTES)
    @Singleton
    static class SecondAttributes implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {
        @Override
        void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
        }

        @Override
        void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request, @Nullable ExecutionResult result,
                   @Nullable Throwable error) {
            if (!result.errors.isEmpty()) {
                attributes.put('app.second', 'yes')
            }
        }
    }

    @Requires(property = 'spec.name', value = NAMED)
    @Singleton
    static class AppSpanName implements SpanNameExtractor<GraphQLServerRequest> {
        @Override
        String extract(GraphQLServerRequest request) {
            'graphql ' + request.operationType + ' ' + (request.operationName ?: 'anonymous')
        }
    }

    @Requires(property = 'spec.name', value = NAME_THROWS)
    @Singleton
    static class AppSpanNameThrows implements SpanNameExtractor<GraphQLServerRequest> {
        @Override
        String extract(GraphQLServerRequest request) {
            throw new IllegalStateException('no name')
        }
    }

    @Requires(property = 'spec.name', value = NAME_NULL)
    @Singleton
    static class AppSpanNameNull implements SpanNameExtractor<GraphQLServerRequest> {
        @Override
        String extract(GraphQLServerRequest request) {
            null
        }
    }

    @Requires(property = 'spec.name', value = NAME_BLANK)
    @Singleton
    static class AppSpanNameBlank implements SpanNameExtractor<GraphQLServerRequest> {
        @Override
        String extract(GraphQLServerRequest request) {
            '  '
        }
    }

    /** Throws in onStart; the next extractor bean still runs. */
    @Requires(property = 'spec.name', value = START_THROWS)
    @Singleton
    static class StartThrows implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {
        @Override
        void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
            throw new IllegalStateException('onStart failed')
        }

        @Override
        void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request, @Nullable ExecutionResult result,
                   @Nullable Throwable error) {
        }
    }

    @Requires(property = 'spec.name', value = START_THROWS)
    @Singleton
    static class AfterStartThrows implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {
        @Override
        void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
            attributes.put('app.after', 'yes')
        }

        @Override
        void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request, @Nullable ExecutionResult result,
                   @Nullable Throwable error) {
        }
    }

    @Requires(property = 'spec.name', value = END_THROWS)
    @Singleton
    static class EndThrows implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {
        @Override
        void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
        }

        @Override
        void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request, @Nullable ExecutionResult result,
                   @Nullable Throwable error) {
            throw new IllegalStateException('onEnd failed')
        }
    }

}
