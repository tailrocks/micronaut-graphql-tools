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
package io.micronaut.graphql.tools.execution;

import graphql.ExecutionInput;
import graphql.language.OperationDefinition;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;

import java.util.Objects;

/**
 * What one operation measured against the depth and complexity limits, as a
 * {@link GraphQLProtectionListener} receives it. The library creates it; an application reads it, and creates one only in
 * its tests. A later version may add a component. It then keeps the constructors of the earlier versions, so code that
 * creates a measurement still compiles and links; a record pattern that names every component does not, so read the
 * components through their accessors.
 *
 * <p>An operation that cannot be measured has no {@link #depth()} or no {@link #complexity()}. An enforced limit rejects such
 * an operation, so it then reports the limit as exceeded: {@link #depthExceeded()} and {@link #complexityExceeded()} say
 * what a limit judges, not only how two numbers compare. {@link #depthObserveOnly()} and
 * {@link #complexityObserveOnly()} describe a limit that is set; without one they are {@code false}, whatever the
 * configuration says.</p>
 *
 * @param operationName         the name of the operation, or {@code null} for an anonymous one; a client chooses it
 * @param operationType         whether the operation is a query, a mutation or a subscription
 * @param depth                 the depth of the operation, or {@code null} when it could not be measured
 * @param maxDepth              {@code protection.max-depth}, or {@code null} when there is no limit
 * @param depthExceeded         whether the depth is over the limit, or an enforced limit rejects the operation because it
 *                              cannot be measured
 * @param depthObserveOnly      whether the depth limit is set and only observes
 * @param complexity            the complexity of the operation, at most {@link Integer#MAX_VALUE}, or {@code null} when it
 *                              could not be measured
 * @param maxComplexity         {@code protection.max-complexity}, or {@code null} when there is no limit
 * @param complexityExceeded    whether the complexity is over the limit, or an enforced limit rejects the operation because
 *                              it cannot be measured
 * @param complexityObserveOnly whether the complexity limit is set and only observes
 * @param executionInput        the input of the execution; {@link #toString()} leaves it out, as it holds the document and
 *                              the variables
 * @since 1.0.0
 */
@Experimental
public record GraphQLProtectionMeasurement(@Nullable String operationName,
                                           OperationDefinition.@NonNull Operation operationType,
                                           @Nullable Integer depth,
                                           @Nullable Integer maxDepth,
                                           boolean depthExceeded,
                                           boolean depthObserveOnly,
                                           @Nullable Integer complexity,
                                           @Nullable Integer maxComplexity,
                                           boolean complexityExceeded,
                                           boolean complexityObserveOnly,
                                           @NonNull ExecutionInput executionInput) {

    /**
     * Checks the components that are never {@code null}.
     */
    public GraphQLProtectionMeasurement {
        Objects.requireNonNull(operationType, "operationType");
        Objects.requireNonNull(executionInput, "executionInput");
    }

    @Override
    public String toString() {
        return "GraphQLProtectionMeasurement[operationName=" + operationName + ", operationType=" + operationType
                + ", depth=" + depth + ", maxDepth=" + maxDepth + ", depthExceeded=" + depthExceeded
                + ", depthObserveOnly=" + depthObserveOnly + ", complexity=" + complexity + ", maxComplexity=" + maxComplexity
                + ", complexityExceeded=" + complexityExceeded + ", complexityObserveOnly=" + complexityObserveOnly + "]";
    }

}
