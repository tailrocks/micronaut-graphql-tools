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

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micronaut.context.ApplicationContext;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

abstract class ObservabilityExampleSpec {

    protected static ExecutionResult execute(ApplicationContext context, String query, String operationName) {
        return context.getBean(GraphQL.class)
                .execute(ExecutionInput.newExecutionInput().query(query).operationName(operationName).build());
    }

    // tag::metrics[]
    @Test
    void aRequestHasATimerTaggedByOperationNameAndOutcome() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = execute(context, "query Hello { observedHello }", "Hello");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            Timer timer = context.getBean(MeterRegistry.class).find("graphql.request")
                    .tags("operation", "Hello", "outcome", "success").timer();
            assertNotNull(timer);
            assertEquals(1, timer.count());
        }
    }
    // end::metrics[]

    // tag::tracing[]
    @Test
    void selectedFieldsGetSpansAndPropertyReadsDoNot() {
        Map<String, Object> properties = Map.of("micronaut.graphql.tools.tracing.fields",
                List.of("Query.observedHello", "ObservedBook.*"));
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = execute(context, "query Both { observedHello observedBook { title } }", "Both");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            List<SpanData> spans = context.getBean(InMemorySpanExporter.class).getFinishedSpanItems();
            assertEquals(List.of("Query.observedHello", "query"),
                    spans.stream().map(SpanData::getName).sorted().collect(Collectors.toList()));
        }
    }
    // end::tracing[]

    // tag::span-name[]
    @Test
    void theRequestSpanIsNamedAfterTheOperationTypeUnlessTheKeyAddsTheName() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED)) {
            execute(context, "query Hello { observedHello }", "Hello");
            assertEquals(List.of("query"), names(context));
        }
        Map<String, Object> properties = Map.of("micronaut.graphql.tools.tracing.add-operation-name-to-span-name", true);
        try (ApplicationContext context = ApplicationContext.run(properties, ObservabilityFixtures.OBSERVED)) {
            execute(context, "query Hello { observedHello }", "Hello");
            assertEquals(List.of("query Hello"), names(context));
        }
    }
    // end::span-name[]

    // tag::new-span[]
    @Test
    void aNewSpanResolverIsAChildOfTheRequestSpan() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = execute(context,
                    "query Work { observedTraced observedTagged(value: \"x\") }", "Work");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            List<SpanData> spans = context.getBean(InMemorySpanExporter.class).getFinishedSpanItems();
            SpanData request = spans.stream().filter(span -> span.getName().equals("query")).findFirst().orElseThrow();
            SpanData work = spans.stream().filter(span -> span.getName().endsWith("#observed.work")).findFirst().orElseThrow();
            SpanData tagged = spans.stream().filter(span -> span.getName().endsWith("#observed.tagged")).findFirst().orElseThrow();
            assertEquals(request.getSpanId(), work.getParentSpanId());
            assertEquals("x", tagged.getAttributes().get(AttributeKey.stringKey("observed.value")));
        }
    }
    // end::new-span[]

    // tag::timed-resolver[]
    @Test
    void aTimedResolverHasATimer() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED)) {
            ExecutionResult result = execute(context, "query Work { observedTimed }", "Work");
            assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());

            Timer timer = context.getBean(MeterRegistry.class).find("observed.timed").timer();
            assertNotNull(timer);
            assertEquals(1, timer.count());
        }
    }
    // end::timed-resolver[]

    // tag::observer-test[]
    @Test
    void anObserverBeanSeesEachStepOfARequest() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED,
                ObservabilityExtensions.EXTENSIONS)) {
            execute(context, "query Hello { observedHello }", "Hello");

            assertEquals(List.of("start", "operationStarted token Hello query", "dispatched token", "end token Hello query errors=0"),
                    context.getBean(ObservabilityExtensions.RecordedRequests.class).events());
        }
    }
    // end::observer-test[]

    // tag::meter-tags-test[]
    @Test
    void aMeterTagsBeanAddsATagToTheRequestTimer() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED,
                ObservabilityExtensions.EXTENSIONS)) {
            execute(context, "query Hello { observedHello }", "Hello");

            Timer timer = context.getBean(MeterRegistry.class).find("graphql.request")
                    .tags("operation", "Hello", "outcome", "success", "type", "query").timer();
            assertNotNull(timer);
            assertEquals(1, timer.count());
        }
    }
    // end::meter-tags-test[]

    // tag::span-extension-test[]
    @Test
    void anExtractorBeanAddsAnAttributeAndAnotherNamesTheRequestSpan() {
        try (ApplicationContext context = ApplicationContext.run(Map.of(), ObservabilityFixtures.OBSERVED,
                ObservabilityExtensions.EXTENSIONS)) {
            execute(context, "query Hello { observedHello }", "Hello");

            SpanData span = context.getBean(InMemorySpanExporter.class).getFinishedSpanItems().get(0);
            assertEquals("graphql query Hello", span.getName());
            assertEquals(0L, span.getAttributes().get(AttributeKey.longKey("app.graphql.errors")));
            assertEquals("Hello", span.getAttributes().get(AttributeKey.stringKey("graphql.operation.name")));
        }
    }
    // end::span-extension-test[]

    private static List<String> names(ApplicationContext context) {
        return context.getBean(InMemorySpanExporter.class).getFinishedSpanItems().stream().map(SpanData::getName)
                .collect(Collectors.toList());
    }

}
