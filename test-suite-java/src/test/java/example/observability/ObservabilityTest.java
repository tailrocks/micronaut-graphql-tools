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
package example.observability;

import graphql.ExecutionResult;
import graphql.execution.instrumentation.Instrumentation;
import io.micrometer.core.instrument.MeterRegistry;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the request timer of the Micrometer module and the spans of the OpenTelemetry module.
class ObservabilityTest extends ObservabilityExampleSpec {

    @Test
    void anExecutionTimeoutWorksWhenTheExecutorMetricsBinderWrapsExecutors() {
        Map<String, Object> properties = Map.of(
                "micronaut.metrics.binders.executor.enabled", true,
                "micronaut.graphql.tools.execution.timeout", "30s");
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = execute(context, "query Hello { observedHello }", "Hello");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        }
    }

    @Test
    void theCardinalityOfTheOperationTagIsCapped() {
        Map<String, Object> properties = Map.of("micronaut.metrics.binders.graphql.max-operations", 2);
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            for (int i = 0; i < 10; i++) {
                execute(context, "query Op" + i + " { observedHello }", null);
            }
            long operations = context.getBean(MeterRegistry.class).find("graphql.request").timers().stream()
                    .map(timer -> timer.getId().getTag("operation")).distinct().count();
            assertEquals(3, operations);
        }
    }

    @Test
    void theLibraryHasOneInstrumentationBeanWhicheverModulesAreOn() {
        assertEquals(1, instrumentations(Map.of()));
        assertEquals(1, instrumentations(Map.of("micronaut.graphql.tools.tracing.enabled", false)));
        assertEquals(1, instrumentations(Map.of("micronaut.metrics.binders.graphql.enabled", false)));
        assertEquals(0, instrumentations(Map.of("micronaut.graphql.tools.tracing.enabled", false,
                "micronaut.metrics.binders.graphql.enabled", false)));
    }

    private static int instrumentations(Map<String, Object> properties) {
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            return context.getBeansOfType(Instrumentation.class).size();
        }
    }

}
