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
package io.micronaut.graphql.tools.micrometer

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.GraphQLContext
import io.micrometer.core.instrument.Meter
import io.micrometer.core.instrument.Tag
import io.micrometer.core.instrument.config.MeterFilter
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.core.annotation.Order
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

/** The tag contributors of the request timer: an application bean adds tags, and the built-in tags and the cap stay as they are. */
class MeterTagsSpec extends AbstractMicrometerSpec {

    static final String TAGGED = 'MicrometerMeterTags'
    static final String FAILING = 'MicrometerMeterTagsFailing'

    private Set<String> tagKeys() {
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.id*.tags.flatten()*.key as Set
    }

    void "a contributor's tags land on the request timer next to the built-in tags"() {
        given:
        start(TAGGED)

        when:
        run('query Hello { hello }', 'Hello')

        then:
        def timer = meters.find(GraphQLMetrics.REQUEST_TIMER)
                .tags('operation', 'Hello', 'outcome', 'success', 'type', 'query', 'tenant', 'acme', 'errors', '0').timer()
        timer != null
        timer.count() == 1
    }

    void "every contributor bean adds its tags, and the result is the one of the request"() {
        given:
        start(TAGGED)

        when:
        run('query Broken { broken }')

        then:
        meters.find(GraphQLMetrics.REQUEST_TIMER)
                .tags('operation', 'Broken', 'outcome', 'error', 'type', 'query', 'tenant', 'acme', 'errors', '1', 'second', 'yes').timer().count() == 1
    }

    void "a request that never reaches an operation gets the null operation type"() {
        given:
        start(TAGGED)

        when:
        run('query Invalid { nothing }')

        then:
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'anonymous', 'outcome', 'error', 'type', 'none').timer().count() == 1
    }

    void "a contributor cannot replace the operation or outcome tag"() {
        given:
        start('MicrometerMeterTagsClash')

        when:
        run('query Hello { hello }', 'Hello')

        then:
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Hello', 'outcome', 'success', 'extra', 'kept').timer().count() == 1
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'hijacked').timer() == null
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('outcome', 'hijacked').timer() == null
    }

    void "the cap on operation names holds, and the contributor still sees the name of the request"() {
        given:
        start(TAGGED, ['micronaut.metrics.binders.graphql.max-operations': 2])

        when:
        (1..5).each { run("query Op$it { hello }") }

        then:
        (meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.id*.getTag('operation') as Set) == ['Op1', 'Op2', 'other'] as Set
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'other').timers()*.id*.getTag('name') as Set == ['Op3', 'Op4', 'Op5'] as Set
    }

    void "a contributor that throws or returns a null tag value loses its own tags and nothing else"() {
        given:
        start(FAILING)

        when:
        def result = run('query Hello { hello }', 'Hello')

        then:
        result.<Map<String, Object>> getData() == [hello: 'world']
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers().size() == 1
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Hello', 'outcome', 'success', 'ok', 'yes').timer().count() == 1
        tagKeys() == ['operation', 'outcome', 'ok'] as Set
    }

    void "a contributor that returns a null element or a tag with a null key or value loses its own tags and the next one still lands"() {
        given:
        start(spec)

        when:
        def result = run('query Hello { hello }', 'Hello')

        then:
        result.<Map<String, Object>> getData() == [hello: 'world']
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers().size() == 1
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Hello', 'outcome', 'success', 'ok', 'yes').timer().count() == 1
        tagKeys() == ['operation', 'outcome', 'ok'] as Set

        where:
        spec << ['MicrometerMeterTagsNullElement', 'MicrometerMeterTagsNullKey', 'MicrometerMeterTagsNullTagValue']
    }

    void "a contributor that drops its tags for an invalid element is logged"() {
        given:
        start('MicrometerMeterTagsNullElement')
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = LoggerFactory.getLogger('io.micronaut.graphql.tools.micrometer.internal.MicrometerObserver') as Logger
        logger.addAppender(appender)

        when:
        run('query Hello { hello }', 'Hello')

        then:
        appender.list.count { it.level == Level.WARN && it.formattedMessage.contains('NullElement') } == 1

        cleanup:
        logger?.detachAppender(appender)
    }

    void "a registry that rejects the timer of a request still gets the DataLoader counters, and the next request is timed"() {
        given:
        start(FAILING, ['micronaut.graphql.tools.execution.data-loader-statistics': true])
        meters.config().meterFilter(new MeterFilter() {
            @Override
            Meter.Id map(Meter.Id id) {
                if (id.getTag('rejected') != null) {
                    throw new IllegalArgumentException('inconsistent tag keys')
                }
                id
            }
        })

        when:
        def rejected = run('query Rejected { loaded }')
        def next = run('query Next { hello }')

        then:
        rejected.<Map<String, Object>> getData() == [loaded: 'title-a']
        next.<Map<String, Object>> getData() == [hello: 'world']
        meters.find(GraphQLMetrics.DATA_LOADER_BATCHES).tag('loader', 'titles').counter().count() == 1d
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Rejected').timer() == null
        meters.find(GraphQLMetrics.REQUEST_TIMER).tags('operation', 'Next', 'outcome', 'success').timer().count() == 1
    }

    void "contributors that throw on every request log their stack trace once for each class, then one line for each request"() {
        given:
        start(FAILING)
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = LoggerFactory.getLogger('io.micronaut.graphql.tools.micrometer.internal.MicrometerObserver') as Logger
        logger.addAppender(appender)

        when:
        run('query Hello { hello }', 'Hello')
        run('query Hello { hello }', 'Hello')

        then:
        def warnings = appender.list.findAll { it.level == Level.WARN }
        warnings.size() == 4
        warnings.count { it.throwableProxy != null } == 2
        warnings.findAll { it.throwableProxy != null }*.formattedMessage.any { it.contains('Throwing') }
        warnings.findAll { it.throwableProxy != null }*.formattedMessage.any { it.contains('NullValue') }

        cleanup:
        logger?.detachAppender(appender)
    }

    void "a registry that rejects the timer on every request logs its stack trace once, then one line for each request"() {
        given:
        start(FAILING)
        meters.config().meterFilter(new MeterFilter() {
            @Override
            Meter.Id map(Meter.Id id) {
                if (id.name == GraphQLMetrics.REQUEST_TIMER) {
                    throw new IllegalArgumentException('inconsistent tag keys')
                }
                id
            }
        })
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        def logger = LoggerFactory.getLogger('io.micronaut.graphql.tools.micrometer.internal.MicrometerObserver') as Logger
        logger.addAppender(appender)

        when:
        run('query Hello { hello }', 'Hello')
        run('query Hello { hello }', 'Hello')

        then:
        def warnings = appender.list.findAll { it.level == Level.WARN && it.formattedMessage.contains('rejected') }
        warnings.size() == 2
        warnings.count { it.throwableProxy != null } == 1

        cleanup:
        logger?.detachAppender(appender)
    }

    void "without a contributor bean the timer has exactly the operation and outcome tags"() {
        given:
        start('MicrometerMetrics')

        when:
        run('query Hello { hello }', 'Hello')
        run('query Broken { broken }')

        then:
        tagKeys() == ['operation', 'outcome'] as Set
        meters.find(GraphQLMetrics.REQUEST_TIMER).timers()*.id*.tags*.toString().sort() ==
                ['[tag(operation=Broken), tag(outcome=error)]', '[tag(operation=Hello), tag(outcome=success)]']
    }

    @Requires(property = 'spec.name', pattern = 'MicrometerMeterTags.*')
    @Singleton
    static class TenantContext implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, io.micronaut.graphql.tools.execution.GraphQLExecutionRequest request) {
            context.put('tenant', 'acme')
        }
    }

    @Requires(property = 'spec.name', value = TAGGED)
    @Singleton
    static class TypeAndTenant implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [Tag.of('type', operationType ?: 'none'), Tag.of('tenant', context.<String> get('tenant') ?: 'none'),
             Tag.of('errors', String.valueOf(result?.errors?.size()))]
        }
    }

    @Requires(property = 'spec.name', value = TAGGED)
    @Singleton
    static class Second implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            result != null && !result.errors.isEmpty() ? [Tag.of('second', 'yes')] : []
        }
    }

    @Requires(property = 'spec.name', value = TAGGED)
    @Singleton
    static class RawName implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            operationName == null ? [] : [Tag.of('name', operationName)]
        }
    }

    @Requires(property = 'spec.name', value = 'MicrometerMeterTagsClash')
    @Singleton
    static class Clash implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [Tag.of('operation', 'hijacked'), Tag.of('outcome', 'hijacked'), Tag.of('extra', 'kept')]
        }
    }

    @Requires(property = 'spec.name', value = FAILING)
    @Singleton
    static class Throwing implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            throw new IllegalStateException('contributor failed')
        }
    }

    @Requires(property = 'spec.name', value = FAILING)
    @Singleton
    static class NullValue implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [Tag.of('region', context.<String> get('region'))]
        }
    }

    @Requires(property = 'spec.name', value = 'MicrometerMeterTagsNullElement')
    @Singleton
    @Order(1)
    static class NullElement implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [null]
        }
    }

    @Requires(property = 'spec.name', value = 'MicrometerMeterTagsNullKey')
    @Singleton
    @Order(1)
    static class NullKey implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [Tag.of('kept', 'no'), tag(null, 'v')]
        }
    }

    @Requires(property = 'spec.name', value = 'MicrometerMeterTagsNullTagValue')
    @Singleton
    @Order(1)
    static class NullTagValue implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [Tag.of('kept', 'no'), tag('k', null)]
        }
    }

    @Requires(property = 'spec.name', pattern = 'MicrometerMeterTagsNull.*')
    @Singleton
    @Order(2)
    static class Valid implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            [Tag.of('ok', 'yes')]
        }
    }

    private static Tag tag(String key, String value) {
        new Tag() {
            @Override
            String getKey() { key }

            @Override
            String getValue() { value }
        }
    }

    @Requires(property = 'spec.name', value = FAILING)
    @Singleton
    static class Healthy implements GraphQLMeterTags {
        @Override
        Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                           GraphQLContext context) {
            operationName == 'Rejected' ? [Tag.of('rejected', 'yes'), Tag.of('ok', 'yes')] : [Tag.of('ok', 'yes')]
        }
    }

}
