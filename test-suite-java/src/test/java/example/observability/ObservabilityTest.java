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
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.ApplicationContext;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    void aDataLoaderBatchHasADurationTimerWhenTheTimingIsOn() {
        Map<String, Object> properties = Map.of("micronaut.graphql.tools.execution.data-loader-timing", true);
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = invoke(context, "query L { observedLoaded }");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            Timer timer = context.getBean(MeterRegistry.class).find("graphql.dataloader.batch.duration")
                    .tags("loader", "observedTitles", "outcome", "success").timer();
            assertNotNull(timer);
            assertEquals(1, timer.count());
        }
    }

    @Test
    void aSharedDataLoaderCacheCountsAMissThenAHit() {
        Map<String, Object> properties = Map.of(
                "micronaut.graphql.tools.execution.shared-data-loaders.observed-titles.scope", "global",
                "micronaut.graphql.tools.execution.shared-data-loaders.observed-titles.max-size", 10);
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            assertTrue(invoke(context, "query L { observedLoaded }").getErrors().isEmpty());
            assertTrue(invoke(context, "query L { observedLoaded }").getErrors().isEmpty());

            MeterRegistry meters = context.getBean(MeterRegistry.class);
            assertEquals(1d, meters.find("graphql.dataloader.cache.lookups")
                    .tags("loader", "observedTitles", "result", "miss").counter().count());
            assertEquals(1d, meters.find("graphql.dataloader.cache.lookups")
                    .tags("loader", "observedTitles", "result", "hit").counter().count());
        }
    }

    @Test
    void aDataLoaderBatchHasASpanThatIsAChildOfTheRequestSpanWhenTheTimingIsOn() {
        Map<String, Object> properties = Map.of("micronaut.graphql.tools.execution.data-loader-timing", true);
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = invoke(context, "query L { observedLoaded }");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            List<SpanData> spans = context.getBean(InMemorySpanExporter.class).getFinishedSpanItems();
            SpanData request = spans.stream().filter(span -> span.getName().equals("query")).findFirst().orElseThrow();
            SpanData batch = spans.stream().filter(span -> span.getName().equals("observedTitles")).findFirst().orElseThrow();
            assertEquals(request.getSpanId(), batch.getParentSpanId());
        }
    }

    @Test
    void noDataLoaderBatchTimerOrSpanExistsWhenTheTimingIsOff() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = invoke(context, "query L { observedLoaded }");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            assertNull(context.getBean(MeterRegistry.class).find("graphql.dataloader.batch.duration").timer());
            assertTrue(context.getBean(InMemorySpanExporter.class).getFinishedSpanItems().stream()
                    .noneMatch(span -> span.getName().equals("observedTitles")));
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

    // the data loaders of the library live in its invocation: a plain GraphQL execution has no registry
    private static ExecutionResult invoke(ApplicationContext context, String query) {
        return Mono.from(context.getBean(GraphQLInvocation.class).invoke(new GraphQLInvocationData(query, null, Map.of()), null, null)).block();
    }

    private static int instrumentations(Map<String, Object> properties) {
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            return context.getBeansOfType(Instrumentation.class).size();
        }
    }

}
