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
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import io.micronaut.core.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The observe-only form of the depth and complexity limits. Each limit is graphql-java's own instrumentation, so the
 * measurement and the comparison with the limit are the ones that enforce the limit; the only difference is that an
 * operation over the limit is logged and runs on instead of being rejected. The log line names the operation, the measured
 * value and the limit, and never the text of the document. An operation that cannot be measured runs as without the limit.
 */
public final class ObserveOnlyLimits {

    private static final Logger LOG = LoggerFactory.getLogger(ObserveOnlyLimits.class);
    private static final ThreadLocal<String> OPERATION = new ThreadLocal<>();

    private ObserveOnlyLimits() {
    }

    /**
     * @param maxDepth the limit that is observed
     * @return an instrumentation that logs an operation deeper than the limit and lets it run
     */
    public static Instrumentation depth(int maxDepth) {
        MeasurementFailures failures = new MeasurementFailures();
        return new MaxQueryDepthInstrumentation(maxDepth, info -> reportNamed("max-depth", info.getDepth(), maxDepth)) {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                return named(failures, "max-depth", parameters, () -> super.beginExecuteOperation(parameters, state));
            }
        };
    }

    /**
     * @param maxComplexity the limit that is observed
     * @param calculator    the complexity calculator, the same one that an enforced limit would use
     * @return an instrumentation that logs an operation more complex than the limit and lets it run
     */
    public static Instrumentation complexity(int maxComplexity, FieldComplexityCalculator calculator) {
        MeasurementFailures failures = new MeasurementFailures();
        return new MaxQueryComplexityInstrumentation(maxComplexity, calculator, info -> reportNamed("max-complexity", info.getComplexity(), maxComplexity)) {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                return named(failures, "max-complexity", parameters, () -> super.beginExecuteOperation(parameters, state));
            }
        };
    }

    private static InstrumentationContext<ExecutionResult> named(MeasurementFailures failures, String limit,
                                                                 InstrumentationExecuteOperationParameters parameters,
                                                                 java.util.function.Supplier<InstrumentationContext<ExecutionResult>> measure) {
        String name = parameters.getExecutionContext().getOperationDefinition().getName();
        OPERATION.set(MeasurementFailures.shown(name));
        try {
            return measure.get();
        } catch (RuntimeException e) {
            unmeasured(failures, parameters, limit, e);
            return SimpleInstrumentationContext.noOp();
        } finally {
            OPERATION.remove();
        }
    }

    /**
     * Observing never changes the answer: the operation runs unmeasured.
     *
     * @param failures   the log throttle of the limit
     * @param parameters the operation
     * @param limit      the name of the limit
     * @param e          why the operation could not be measured
     */
    static void unmeasured(MeasurementFailures failures, InstrumentationExecuteOperationParameters parameters,
                           String limit, RuntimeException e) {
        failures.warn(LOG, parameters, limit, e, "it runs; observe-only");
    }

    /**
     * The line of an operation over an observe-only limit.
     *
     * @param operationName the name of the operation, or {@code null}
     * @param limit         the name of the limit
     * @param measured      what the operation measured
     * @param max           the limit
     */
    static void report(@Nullable String operationName, String limit, int measured, int max) {
        LOG.info("GraphQL operation {} measured {} {} over the {} limit {}; observe-only, so it runs",
                MeasurementFailures.shown(operationName), limit.substring(4), measured, limit, max);
    }

    private static Boolean reportNamed(String limit, int measured, int max) {
        report(OPERATION.get(), limit, measured, max);
        return Boolean.FALSE;
    }

}
