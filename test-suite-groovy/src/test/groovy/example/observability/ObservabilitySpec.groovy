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
package example.observability

import graphql.ExecutionResult
import graphql.execution.instrumentation.Instrumentation
import io.micrometer.core.instrument.MeterRegistry
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.ApplicationContext
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import reactor.core.publisher.Mono

// The Groovy suite runs on the JVM: the request timer of the Micrometer module and the spans of the OpenTelemetry module.
class ObservabilitySpec extends ObservabilityExampleSpec {

    void 'the cardinality of the operation tag is capped'() {
        given:
        ApplicationContext context = ApplicationContext.run(
                ['micronaut.metrics.binders.graphql.max-operations': 2], ObservabilityFixtures.OBSERVED)

        when:
        (0..<10).each { execute(context, "query Op$it { observedHello }", null) }
        def operations = context.getBean(MeterRegistry).find('graphql.request').timers()*.id*.getTag('operation').unique()

        then:
        operations.size() == 3

        cleanup:
        context.close()
    }

    void 'a DataLoader batch has a duration timer when the timing is on'() {
        given:
        ApplicationContext context = ApplicationContext.run(
                ['micronaut.graphql.tools.execution.data-loader-timing': true], ObservabilityFixtures.OBSERVED)

        when:
        def result = invoke(context, 'query L { observedLoaded }')
        def timer = context.getBean(MeterRegistry).find('graphql.dataloader.batch.duration')
                .tags('loader', 'observedTitles', 'outcome', 'success').timer()

        then:
        result.errors.isEmpty()
        timer != null
        timer.count() == 1

        cleanup:
        context.close()
    }

    void 'a shared DataLoader cache counts a miss then a hit'() {
        given:
        ApplicationContext context = ApplicationContext.run(
                ['micronaut.graphql.tools.execution.shared-data-loaders.observed-titles.scope': 'global', 'micronaut.graphql.tools.execution.shared-data-loaders.observed-titles.max-size': 10], ObservabilityFixtures.OBSERVED)

        when:
        def first = invoke(context, 'query L { observedLoaded }')
        def second = invoke(context, 'query L { observedLoaded }')
        def meters = context.getBean(MeterRegistry)

        then:
        first.errors.isEmpty()
        second.errors.isEmpty()
        meters.find('graphql.dataloader.cache.lookups').tags('loader', 'observedTitles', 'result', 'miss').counter().count() == 1d
        meters.find('graphql.dataloader.cache.lookups').tags('loader', 'observedTitles', 'result', 'hit').counter().count() == 1d

        cleanup:
        context.close()
    }

    void 'a DataLoader batch has a span that is a child of the request span when the timing is on'() {
        given:
        ApplicationContext context = ApplicationContext.run(
                ['micronaut.graphql.tools.execution.data-loader-timing': true], ObservabilityFixtures.OBSERVED)

        when:
        def result = invoke(context, 'query L { observedLoaded }')
        def spans = context.getBean(InMemorySpanExporter).finishedSpanItems
        def request = spans.find { it.name == 'query' }
        def batch = spans.find { it.name == 'observedTitles' }

        then:
        result.errors.isEmpty()
        request != null
        batch != null
        batch.parentSpanId == request.spanId

        cleanup:
        context.close()
    }

    void 'no DataLoader batch timer or span exists when the timing is off'() {
        given:
        ApplicationContext context = ApplicationContext.run([:], ObservabilityFixtures.OBSERVED)

        when:
        def result = invoke(context, 'query L { observedLoaded }')

        then:
        result.errors.isEmpty()
        context.getBean(MeterRegistry).find('graphql.dataloader.batch.duration').timer() == null
        context.getBean(InMemorySpanExporter).finishedSpanItems.every { it.name != 'observedTitles' }

        cleanup:
        context.close()
    }

    void 'the library has one Instrumentation bean whichever modules are on'() {
        expect:
        instrumentations(properties) == count

        where:
        properties                                                                                                  | count
        [:]                                                                                                         | 1
        ['micronaut.graphql.tools.tracing.enabled': false]                                                          | 1
        ['micronaut.metrics.binders.graphql.enabled': false]                                                        | 1
        ['micronaut.graphql.tools.tracing.enabled': false, 'micronaut.metrics.binders.graphql.enabled': false]      | 0
    }

    // the data loaders of the library live in its invocation: a plain GraphQL execution has no registry
    private static ExecutionResult invoke(ApplicationContext context, String query) {
        Mono.from(context.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData(query, null, [:]), null, null)).block()
    }

    private static int instrumentations(Map<String, Object> properties) {
        ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)
        try {
            return context.getBeansOfType(Instrumentation).size()
        } finally {
            context.close()
        }
    }
}
