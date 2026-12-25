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
package io.micronaut.graphql.tools.internal.protection;

import graphql.execution.ExecutionContext;
import graphql.language.OperationDefinition;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ProtectionConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement;

/** Judges what an operation measured against the limits. */
@Internal
final class Measurement {

    private Measurement() {
    }

    static GraphQLProtectionMeasurement of(ProtectionConfiguration protection, ExecutionContext context,
                                           @Nullable Integer depth, @Nullable Integer complexity) {
        int maxDepth = protection.getMaxDepth();
        int maxComplexity = protection.getMaxComplexity();
        boolean depthObserveOnly = maxDepth > 0 && protection.isMaxDepthObserveOnly();
        boolean complexityObserveOnly = maxComplexity > 0 && protection.isMaxComplexityObserveOnly();
        OperationDefinition operation = context.getOperationDefinition();
        return new GraphQLProtectionMeasurement(operation.getName(), operation.getOperation(),
                depth, maxDepth > 0 ? maxDepth : null, exceeded(depth, maxDepth, depthObserveOnly), depthObserveOnly,
                complexity, maxComplexity > 0 ? maxComplexity : null,
                exceeded(complexity, maxComplexity, complexityObserveOnly), complexityObserveOnly,
                context.getExecutionInput());
    }

    private static boolean exceeded(@Nullable Integer measured, int max, boolean observeOnly) {
        if (max == 0) {
            return false;
        }
        // an enforced limit rejects what it cannot measure
        return measured == null ? !observeOnly : measured > max;
    }
}
