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
import graphql.analysis.FieldComplexityCalculator;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.OperationDefinition;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ProtectionConfiguration;

/**
 * The depth and complexity limits and the listeners of {@code count-fragments: expanded}: one instrumentation that counts an
 * operation once with {@link SelectionCounter}, tells the listeners and then judges it, the depth limit first. An enforced
 * limit rejects and an observe-only limit logs exactly as graphql-java's own instrumentations do for the {@code deduplicated}
 * counting.
 */
@Internal
public final class ExpandedLimits extends SimplePerformantInstrumentation {

    private final int maxDepth;
    private final boolean depthObserveOnly;
    private final MeasurementFailures depthFailures = new MeasurementFailures();
    private final int maxComplexity;
    private final boolean complexityObserveOnly;
    private final MeasurementFailures complexityFailures = new MeasurementFailures();

    @Nullable
    private final FieldComplexityCalculator calculator;
    @Nullable
    private final ProtectionListeners listeners;

    private ExpandedLimits(ProtectionConfiguration protection, @Nullable FieldComplexityCalculator calculator,
                           @Nullable ProtectionListeners listeners) {
        this.maxDepth = protection.getMaxDepth();
        this.depthObserveOnly = protection.isMaxDepthObserveOnly();
        this.maxComplexity = protection.getMaxComplexity();
        this.complexityObserveOnly = protection.isMaxComplexityObserveOnly();
        // the calculator is asked only when someone reads the complexity
        this.calculator = maxComplexity > 0 || listeners != null ? calculator : null;
        this.listeners = listeners;
    }

    /**
     * @param protection the settings
     * @param calculator the application's complexity calculator, or {@code null} for one point per field
     * @param listeners  the listeners, or {@code null}; without them at least one of the two limits is set
     * @return the instrumentation
     */
    static Instrumentation create(ProtectionConfiguration protection, @Nullable FieldComplexityCalculator calculator,
                                  @Nullable ProtectionListeners listeners) {
        return new ExpandedLimits(protection, calculator, listeners);
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                          InstrumentationState state) {
        ExecutionContext context = parameters.getExecutionContext();
        SelectionCounter.Size size;
        try {
            size = count(context);
        } catch (RuntimeException e) {
            if (listeners != null) {
                listeners.failed(e);
            }
            if (maxDepth > 0) {
                unmeasured(parameters, "max-depth", maxDepth, depthObserveOnly, depthFailures, e);
            }
            if (maxComplexity > 0) {
                unmeasured(parameters, "max-complexity", maxComplexity, complexityObserveOnly, complexityFailures, e);
            }
            return SimpleInstrumentationContext.noOp();
        }
        RuntimeException unweighed = size.failure();
        if (listeners != null) {
            if (unweighed == null) {
                listeners.measured(context, size.depth(), size.complexity());
            } else {
                listeners.failed(unweighed);
            }
        }
        if (maxDepth > 0 && size.depth() > maxDepth) {
            exceeded(context, "depth", size.depth(), maxDepth, depthObserveOnly);
        }
        if (maxComplexity > 0) {
            if (unweighed != null) {
                unmeasured(parameters, "max-complexity", maxComplexity, complexityObserveOnly, complexityFailures, unweighed);
            } else if (size.complexity() > maxComplexity) {
                exceeded(context, "complexity", size.complexity(), maxComplexity, complexityObserveOnly);
            }
        }
        return SimpleInstrumentationContext.noOp();
    }

    private SelectionCounter.Size count(ExecutionContext context) {
        SelectionCounter counter = new SelectionCounter(context.getFragmentsByName(), context.getCoercedVariables().toMap());
        OperationDefinition operation = context.getOperationDefinition();
        if (calculator == null) {
            return counter.count(operation.getSelectionSet());
        }
        GraphQLSchema schema = context.getGraphQLSchema();
        GraphQLObjectType root = switch (operation.getOperation()) {
            case QUERY -> schema.getQueryType();
            case MUTATION -> schema.getMutationType();
            case SUBSCRIPTION -> schema.getSubscriptionType();
        };
        return counter.weighedBy(calculator, schema).count(operation.getSelectionSet(), root);
    }

    private void unmeasured(InstrumentationExecuteOperationParameters parameters, String limit, int max, boolean observeOnly,
                            MeasurementFailures failures, RuntimeException e) {
        if (observeOnly) {
            ObserveOnlyLimits.unmeasured(failures, parameters, limit, e);
            return;
        }
        if (listeners != null) {
            listeners.rejected(parameters.getExecutionContext(), limit, max);
        }
        throw EnforcedLimits.unmeasured(failures, parameters, limit, e);
    }

    private void exceeded(ExecutionContext context, String measure, int measured, int max, boolean observeOnly) {
        if (observeOnly) {
            ObserveOnlyLimits.report(context.getOperationDefinition().getName(), "max-" + measure, measured, max);
            return;
        }
        if (listeners != null) {
            listeners.rejected(context, "max-" + measure, max);
        }
        // the message of graphql-java's own limit
        throw new AbortExecutionException("maximum query " + measure + " exceeded " + measured + " > " + max);
    }
}
