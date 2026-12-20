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

import graphql.analysis.FieldComplexityCalculator
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import jakarta.inject.Singleton

const val PROTECTION_EXTENSIONS = "protection-extensions"

@Factory
@Requires(env = [PROTECTION_EXTENSIONS])
class ProtectionExtensionsFactory {

    // tag::calculator[]
    @Singleton
    fun listWeights(): FieldComplexityCalculator =
        // a field with a limit argument costs its page size times what one item costs; any other field costs 1 and its children
        FieldComplexityCalculator { environment, childComplexity ->
            val limit = environment.arguments["limit"]
            // the size is clamped at 0 and the product is a long: an int product wraps, and a negative size would lower the cost
            val size = if (limit is Int) maxOf(limit, 0).toLong() else 1L
            // a negative result is floored at 0
            maxOf(0L, minOf(1L + size * childComplexity, MAX_FIELD_COST.toLong())).toInt()
        }

    private companion object {
        // graphql-java adds the costs of siblings in an int, so one field's cost is capped well below Int.MAX_VALUE
        const val MAX_FIELD_COST = 1 shl 20
    }
    // end::calculator[]

}
