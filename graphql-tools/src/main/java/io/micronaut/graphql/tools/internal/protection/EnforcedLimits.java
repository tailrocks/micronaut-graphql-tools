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
import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.execution.AbortExecutionException;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import io.micronaut.core.annotation.Internal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The enforced form of the depth and complexity limits: graphql-java's own instrumentations, which also reject an operation
 * that they cannot measure. graphql-java coerces the arguments of every field while it measures, also of a field that the
 * execution would skip, so the measurement can fail on an operation that is otherwise answered. Such an operation must not
 * run unmeasured, so it is answered like one over the limit.
 */
@Internal
public final class EnforcedLimits {

    private static final Logger LOG = LoggerFactory.getLogger(EnforcedLimits.class);

    private EnforcedLimits() {
    }

    /**
     * @param maxDepth the limit
     * @return graphql-java's depth limit, which rejects an operation that it cannot measure
     */
    public static Instrumentation depth(int maxDepth) {
        MeasurementFailures failures = new MeasurementFailures();
        return new MaxQueryDepthInstrumentation(maxDepth) {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                try {
                    return super.beginExecuteOperation(parameters, state);
                } catch (AbortExecutionException e) {
                    throw e;
                } catch (RuntimeException e) {
                    throw unmeasured(failures, parameters, "max-depth", e);
                }
            }
        };
    }

    /**
     * @param maxComplexity the limit
     * @param calculator    the complexity calculator
     * @return graphql-java's complexity limit, which rejects an operation that it cannot measure
     */
    public static Instrumentation complexity(int maxComplexity, FieldComplexityCalculator calculator) {
        MeasurementFailures failures = new MeasurementFailures();
        return new MaxQueryComplexityInstrumentation(maxComplexity, calculator) {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                try {
                    return super.beginExecuteOperation(parameters, state);
                } catch (AbortExecutionException e) {
                    throw e;
                } catch (RuntimeException e) {
                    throw unmeasured(failures, parameters, "max-complexity", e);
                }
            }
        };
    }

    static AbortExecutionException unmeasured(MeasurementFailures failures, InstrumentationExecuteOperationParameters parameters,
                                                      String limit, RuntimeException e) {
        failures.warn(LOG, parameters, limit, e, "it was rejected");
        return new AbortExecutionException("The operation could not be measured against the " + limit
                + " limit, so it was not executed. Check the variables and arguments for a null where the schema requires a value.");
    }
}
