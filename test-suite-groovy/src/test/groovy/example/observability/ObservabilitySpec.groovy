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

import graphql.execution.instrumentation.Instrumentation
import io.micrometer.core.instrument.MeterRegistry
import io.micronaut.context.ApplicationContext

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

    private static int instrumentations(Map<String, Object> properties) {
        ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)
        try {
            return context.getBeansOfType(Instrumentation).size()
        } finally {
            context.close()
        }
    }
}
