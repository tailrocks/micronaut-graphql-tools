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
import graphql.ExecutionResult
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.ApplicationContext
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono

// Runs on the JVM and as a native binary (nativeTest): the request timer of the Micrometer module and the spans of the OpenTelemetry module.
class ObservabilityTest : ObservabilityExampleSpec() {

    @Test
    fun theCardinalityOfTheOperationTagIsCapped() {
        val properties = mapOf("micronaut.metrics.binders.graphql.max-operations" to 2)
        ApplicationContext.run(properties, OBSERVED).use { context ->
            for (i in 0 until 10) {
                execute(context, "query Op$i { observedHello }", null)
            }
            val operations = context.getBean(MeterRegistry::class.java).find("graphql.request").timers()
                .map { it.id.getTag("operation") }.distinct().size
            assertEquals(3, operations)
        }
    }

    @Test
    fun aDataLoaderBatchHasADurationTimerWhenTheTimingIsOn() {
        val properties = mapOf("micronaut.graphql.tools.execution.data-loader-timing" to true)
        ApplicationContext.run(properties, OBSERVED).use { context ->
            val result = invoke(context, "query L { observedLoaded }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            val timer = checkNotNull(
                context.getBean(MeterRegistry::class.java).find("graphql.dataloader.batch.duration")
                    .tags("loader", "observedTitles", "outcome", "success").timer(),
            ) { "no graphql.dataloader.batch.duration timer tagged loader=observedTitles, outcome=success" }
            assertEquals(1, timer.count())
        }
    }

    @Test
    fun aSharedDataLoaderCacheCountsAMissThenAHit() {
        val properties = mapOf(
            "micronaut.graphql.tools.execution.shared-data-loaders.observed-titles.scope" to "global",
            "micronaut.graphql.tools.execution.shared-data-loaders.observed-titles.max-size" to 10,
        )
        ApplicationContext.run(properties, OBSERVED).use { context ->
            assertTrue(invoke(context, "query L { observedLoaded }").errors.isEmpty())
            assertTrue(invoke(context, "query L { observedLoaded }").errors.isEmpty())

            val meters = context.getBean(MeterRegistry::class.java)
            assertEquals(
                1.0,
                checkNotNull(
                    meters.find("graphql.dataloader.cache.lookups").tags("loader", "observedTitles", "result", "miss").counter(),
                ) { "no miss counter for loader=observedTitles" }.count(),
            )
            assertEquals(
                1.0,
                checkNotNull(
                    meters.find("graphql.dataloader.cache.lookups").tags("loader", "observedTitles", "result", "hit").counter(),
                ) { "no hit counter for loader=observedTitles" }.count(),
            )
        }
    }

    @Test
    fun aDataLoaderBatchHasASpanThatIsAChildOfTheRequestSpanWhenTheTimingIsOn() {
        val properties = mapOf("micronaut.graphql.tools.execution.data-loader-timing" to true)
        ApplicationContext.run(properties, OBSERVED).use { context ->
            val result = invoke(context, "query L { observedLoaded }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            val spans = context.getBean(InMemorySpanExporter::class.java).finishedSpanItems
            val request = spans.first { it.name == "query" }
            val batch = spans.first { it.name == "observedTitles" }
            assertEquals(request.spanId, batch.parentSpanId)
        }
    }

    @Test
    fun noDataLoaderBatchTimerOrSpanExistsWhenTheTimingIsOff() {
        ApplicationContext.run(emptyMap<String, Any>(), OBSERVED).use { context ->
            val result = invoke(context, "query L { observedLoaded }")
            assertTrue(result.errors.isEmpty(), result.errors.toString())

            assertNull(context.getBean(MeterRegistry::class.java).find("graphql.dataloader.batch.duration").timer())
            assertTrue(context.getBean(InMemorySpanExporter::class.java).finishedSpanItems.none { it.name == "observedTitles" })
        }
    }

    @Test
    fun theLibraryHasOneInstrumentationBeanWhicheverModulesAreOn() {
        assertEquals(1, instrumentations(emptyMap()))
        assertEquals(1, instrumentations(mapOf("micronaut.graphql.tools.tracing.enabled" to false)))
        assertEquals(1, instrumentations(mapOf("micronaut.metrics.binders.graphql.enabled" to false)))
        assertEquals(
            0,
            instrumentations(
                mapOf(
                    "micronaut.graphql.tools.tracing.enabled" to false,
                    "micronaut.metrics.binders.graphql.enabled" to false,
                ),
            ),
        )
    }

    private fun instrumentations(properties: Map<String, Any>): Int =
        ApplicationContext.run(properties, OBSERVED).use { context ->
            context.getBeansOfType(Instrumentation::class.java).size
        }

    // the data loaders of the library live in its invocation: a plain GraphQL execution has no registry
    private fun invoke(context: ApplicationContext, query: String): ExecutionResult =
        checkNotNull(
            Mono.from(context.getBean(GraphQLInvocation::class.java).invoke(GraphQLInvocationData(query, null, emptyMap()), null, null)).block(),
        ) { "the invocation emitted no result" }
}
