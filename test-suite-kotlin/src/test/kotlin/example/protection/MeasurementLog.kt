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
package example.protection

import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener
import jakarta.inject.Singleton
import java.util.concurrent.CopyOnWriteArrayList

const val MEASUREMENT_LOG = "measurement-log"

// tag::listener[]
@Singleton
@Requires(env = [MEASUREMENT_LOG])
class MeasurementLog : GraphQLProtectionListener {

    private val recorded = CopyOnWriteArrayList<String>()

    override fun onMeasured(measurement: GraphQLProtectionMeasurement) {
        // record the numbers in a histogram; tag it with the name only when the names are bounded
        val name = measurement.operationName()
        recorded.add("measured $name depth=${measurement.depth()} complexity=${measurement.complexity()}")
        // an enforced limit that is exceeded rejects the operation
        if (measurement.depthExceeded() && !measurement.depthObserveOnly()) {
            recorded.add("rejected $name max-depth=${measurement.maxDepth()}")
        }
        if (measurement.complexityExceeded() && !measurement.complexityObserveOnly()) {
            recorded.add("rejected $name max-complexity=${measurement.maxComplexity()}")
        }
    }
    // end::listener[]

    fun lines(): List<String> = recorded

}
