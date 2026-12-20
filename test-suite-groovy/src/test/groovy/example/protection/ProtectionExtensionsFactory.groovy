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

@Factory
@Requires(env = ProtectionExtensionsFactory.ENVIRONMENT)
class ProtectionExtensionsFactory {

    static final String ENVIRONMENT = 'protection-extensions'

    // tag::calculator[]
    // graphql-java adds the costs of siblings in an int, so one field's cost is capped well below Integer.MAX_VALUE
    private static final int MAX_FIELD_COST = 1 << 20

    @Singleton
    FieldComplexityCalculator listWeights() {
        // a field with a limit argument costs its page size times what one item costs; any other field costs 1 and its children
        { environment, childComplexity ->
            Object limit = environment.arguments.get('limit')
            // the size is clamped at 0 and the product is a long: an int product wraps, and a negative size would lower the cost
            long size = limit instanceof Integer ? Math.max((int) limit, 0) : 1
            // a negative result is floored at 0
            (int) Math.max(0L, Math.min(1L + size * (int) childComplexity, MAX_FIELD_COST))
        } as FieldComplexityCalculator
    }
    // end::calculator[]

}
