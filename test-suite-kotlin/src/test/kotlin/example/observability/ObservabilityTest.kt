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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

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
}
