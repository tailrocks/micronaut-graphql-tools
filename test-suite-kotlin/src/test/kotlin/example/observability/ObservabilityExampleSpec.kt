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

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import io.micrometer.core.instrument.MeterRegistry
import io.micronaut.context.ApplicationContext
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

abstract class ObservabilityExampleSpec {

    protected fun execute(context: ApplicationContext, query: String, operationName: String?): ExecutionResult =
        context.getBean(GraphQL::class.java)
            .execute(ExecutionInput.newExecutionInput().query(query).operationName(operationName).build())

    // tag::metrics[]
    @Test
    fun aRequestHasATimerTaggedByOperationNameAndOutcome() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED).use { context ->
            val result = execute(context, "query Hello { observedHello }", "Hello")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            val timer = checkNotNull(
                context.getBean(MeterRegistry::class.java).find("graphql.request")
                    .tags("operation", "Hello", "outcome", "success").timer(),
            ) { "no graphql.request timer tagged operation=Hello, outcome=success" }
            assertEquals(1, timer.count())
        }
    }
    // end::metrics[]

    // tag::tracing[]
    @Test
    fun selectedFieldsGetSpansAndPropertyReadsDoNot() {
        val properties = mapOf(
            "micronaut.graphql.tools.tracing.fields" to listOf("Query.observedHello", "ObservedBook.*")
        )
        ApplicationContext.run(properties, OBSERVED).use { context ->
            val result = execute(context, "query Both { observedHello observedBook { title } }", "Both")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            val spans = context.getBean(InMemorySpanExporter::class.java).finishedSpanItems
            assertEquals(listOf("Query.observedHello", "query"), spans.map { it.name }.sorted())
        }
    }
    // end::tracing[]

    // tag::span-name[]
    @Test
    fun theRequestSpanIsNamedAfterTheOperationTypeUnlessTheKeyAddsTheName() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED).use { context ->
            execute(context, "query Hello { observedHello }", "Hello")
            assertEquals(listOf("query"), names(context))
        }
        val properties = mapOf("micronaut.graphql.tools.tracing.add-operation-name-to-span-name" to true)
        ApplicationContext.run(properties, OBSERVED).use { context ->
            execute(context, "query Hello { observedHello }", "Hello")
            assertEquals(listOf("query Hello"), names(context))
        }
    }
    // end::span-name[]

    // tag::new-span[]
    @Test
    fun aNewSpanResolverIsAChildOfTheRequestSpan() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED).use { context ->
            val result = execute(context, "query Work { observedTraced observedTagged(value: \"x\") }", "Work")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            val spans = context.getBean(InMemorySpanExporter::class.java).finishedSpanItems
            val request = spans.first { it.name == "query" }
            val work = spans.first { it.name.endsWith("#observed.work") }
            val tagged = spans.first { it.name.endsWith("#observed.tagged") }
            assertEquals(request.spanId, work.parentSpanId)
            assertEquals("x", tagged.attributes.get(AttributeKey.stringKey("observed.value")))
        }
    }
    // end::new-span[]

    // tag::timed-resolver[]
    @Test
    fun aTimedResolverHasATimer() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED).use { context ->
            val result = execute(context, "query Work { observedTimed }", "Work")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            val timer = checkNotNull(context.getBean(MeterRegistry::class.java).find("observed.timed").timer()) { "no observed.timed timer" }
            assertEquals(1, timer.count())
        }
    }
    // end::timed-resolver[]

    // tag::observer-test[]
    @Test
    fun anObserverBeanSeesEachStepOfARequest() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED, EXTENSIONS).use { context ->
            execute(context, "query Hello { observedHello }", "Hello")

            assertEquals(
                listOf("start", "operationStarted token Hello query", "dispatched token", "end token Hello query errors=0"),
                context.getBean(RecordedRequests::class.java).events,
            )
        }
    }
    // end::observer-test[]

    // tag::meter-tags-test[]
    @Test
    fun aMeterTagsBeanAddsATagToTheRequestTimer() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED, EXTENSIONS).use { context ->
            execute(context, "query Hello { observedHello }", "Hello")

            val timer = checkNotNull(
                context.getBean(MeterRegistry::class.java).find("graphql.request")
                    .tags("operation", "Hello", "outcome", "success", "type", "query").timer(),
            ) { "no graphql.request timer tagged type=query" }
            assertEquals(1, timer.count())
        }
    }
    // end::meter-tags-test[]

    // tag::span-extension-test[]
    @Test
    fun anExtractorBeanAddsAnAttributeAndAnotherNamesTheRequestSpan() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED, EXTENSIONS).use { context ->
            execute(context, "query Hello { observedHello }", "Hello")

            val span = context.getBean(InMemorySpanExporter::class.java).finishedSpanItems.first()
            assertEquals("graphql query Hello", span.name)
            assertEquals(0L, span.attributes.get(AttributeKey.longKey("app.graphql.errors")))
            assertEquals("Hello", span.attributes.get(AttributeKey.stringKey("graphql.operation.name")))
        }
    }
    // end::span-extension-test[]

    private fun names(context: ApplicationContext): List<String> =
        context.getBean(InMemorySpanExporter::class.java).finishedSpanItems.map { it.name }

}
