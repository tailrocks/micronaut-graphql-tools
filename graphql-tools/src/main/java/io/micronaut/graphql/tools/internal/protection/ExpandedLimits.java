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

import graphql.ExecutionResult;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ProtectionConfiguration;

/**
 * The depth and complexity limits of {@code count-fragments: expanded}: one instrumentation that counts an operation once
 * with {@link SelectionCounter} and then judges it, the depth limit first. An enforced limit rejects and an observe-only limit
 * logs exactly as graphql-java's own instrumentations do for the {@code deduplicated} counting.
 */
@Internal
public final class ExpandedLimits extends SimplePerformantInstrumentation {

    private final int maxDepth;
    private final boolean depthObserveOnly;
    private final MeasurementFailures depthFailures = new MeasurementFailures();
    private final int maxComplexity;
    private final boolean complexityObserveOnly;
    private final MeasurementFailures complexityFailures = new MeasurementFailures();

    private final ProtectionConfiguration protection;
    private final ProtectionListeners listeners;

    private ExpandedLimits(ProtectionConfiguration protection, @Nullable ProtectionListeners listeners) {
        this.protection = protection;
        this.listeners = listeners;
        this.maxDepth = protection.getMaxDepth();
        this.depthObserveOnly = protection.isMaxDepthObserveOnly();
        this.maxComplexity = protection.getMaxComplexity();
        this.complexityObserveOnly = protection.isMaxComplexityObserveOnly();
    }

    /**
     * @param protection the settings, with at least one of the two limits set, or any when there are listeners
     * @param listeners  who is told the numbers, or {@code null} when there is no listener bean
     * @return the instrumentation that applies them
     */
    public static Instrumentation create(ProtectionConfiguration protection, @Nullable ProtectionListeners listeners) {
        return new ExpandedLimits(protection, listeners);
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                          InstrumentationState state) {
        ExecutionContext context = parameters.getExecutionContext();
        Integer depth = null;
        Integer complexity = null;
        RuntimeException failure = null;
        try {
            SelectionCounter.Size size = new SelectionCounter(context.getFragmentsByName(), context.getCoercedVariables().toMap())
                    .count(context.getOperationDefinition().getSelectionSet());
            depth = size.depth();
            complexity = size.complexity();
        } catch (RuntimeException e) {
            failure = e;
        }
        if (listeners != null) {
            if (failure != null) {
                listeners.failed(failure);
            }
            listeners.measured(Measurement.of(protection, context, depth, complexity));
        }
        if (maxDepth > 0) {
            if (depth == null) {
                unmeasured(parameters, "max-depth", depthObserveOnly, depthFailures, failure);
            } else if (depth > maxDepth) {
                exceeded(context, "depth", depth, maxDepth, depthObserveOnly);
            }
        }
        if (maxComplexity > 0) {
            if (complexity == null) {
                unmeasured(parameters, "max-complexity", complexityObserveOnly, complexityFailures, failure);
            } else if (complexity > maxComplexity) {
                exceeded(context, "complexity", complexity, maxComplexity, complexityObserveOnly);
            }
        }
        return SimpleInstrumentationContext.noOp();
    }

    private static void unmeasured(InstrumentationExecuteOperationParameters parameters, String limit, boolean observeOnly,
                                   MeasurementFailures failures, RuntimeException e) {
        if (!observeOnly) {
            throw EnforcedLimits.unmeasured(failures, parameters, limit, e);
        }
        ObserveOnlyLimits.unmeasured(failures, parameters, limit, e);
    }

    private static void exceeded(ExecutionContext context, String measure, int measured, int max, boolean observeOnly) {
        if (!observeOnly) {
            // the message of graphql-java's own limit
            throw new AbortExecutionException("maximum query " + measure + " exceeded " + measured + " > " + max);
        }
        ObserveOnlyLimits.report(context.getOperationDefinition().getName(), "max-" + measure, measured, max);
    }
}
