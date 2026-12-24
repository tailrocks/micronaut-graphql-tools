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
import graphql.analysis.QueryComplexityCalculator;
import graphql.analysis.QueryTraverser;
import graphql.analysis.QueryVisitorFieldEnvironment;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;

/**
 * The {@link GraphQLProtectionListener} beans of the library's {@code GraphQL} bean, and the two instrumentations that call
 * them. The library creates this class only when at least one listener bean exists, so an application without a listener
 * has none of it on the request path.
 *
 * <p>{@link #measuring} measures every executed operation with graphql-java's own counting (the traversal that
 * {@code MaxQueryDepthInstrumentation} makes, and {@code QueryComplexityCalculator}, which
 * {@code MaxQueryComplexityInstrumentation} uses, with the same {@link FieldComplexityCalculator}). That is two traversals,
 * one for each number, because graphql-java computes the complexity inside its own calculator, and a single traversal that
 * produced both would copy that calculator's rules; the {@link FieldComplexityCalculator} therefore runs once for each field
 * in the measurement, and once more in the complexity limit when one is set. The enforced limits are
 * graphql-java's own instrumentations, subclassed to report the {@link AbortExecutionException} that they throw as a
 * rejection, and to reject an operation that they cannot measure, as {@link EnforcedLimits} does.</p>
 */
@Internal
public final class ProtectionListeners {

    private static final Logger LOG = LoggerFactory.getLogger(ProtectionListeners.class);

    private static final long LOG_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);

    private final GraphQLProtectionListener[] listeners;

    /** What failed, and when it was last logged: a failure is logged at most once a minute. */
    private final ConcurrentMap<String, Failure> failures = new ConcurrentHashMap<>();

    /**
     * @param listeners the listener beans, in bean order; not empty
     */
    public ProtectionListeners(List<GraphQLProtectionListener> listeners) {
        this.listeners = listeners.toArray(new GraphQLProtectionListener[0]);
    }

    /**
     * @param calculator the complexity calculator of the limit
     * @return an instrumentation that reports the depth and the complexity of every executed operation; install it before the
     * limits, so that a rejected operation is measured too
     */
    public Instrumentation measuring(FieldComplexityCalculator calculator) {
        return new SimplePerformantInstrumentation() {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                measure(parameters.getExecutionContext(), calculator);
                return SimpleInstrumentationContext.noOp();
            }
        };
    }

    /**
     * @param maxDepth the limit
     * @return graphql-java's depth limit, which also reports a rejection to the listeners
     */
    public Instrumentation depth(int maxDepth) {
        MeasurementFailures unmeasurable = new MeasurementFailures();
        return new MaxQueryDepthInstrumentation(maxDepth) {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                try {
                    return super.beginExecuteOperation(parameters, state);
                } catch (AbortExecutionException e) {
                    rejected(parameters.getExecutionContext(), "max-depth", maxDepth);
                    throw e;
                } catch (RuntimeException e) {
                    rejected(parameters.getExecutionContext(), "max-depth", maxDepth);
                    throw EnforcedLimits.unmeasured(unmeasurable, parameters, "max-depth", e);
                }
            }
        };
    }

    /**
     * @param maxComplexity the limit
     * @param calculator    the complexity calculator
     * @return graphql-java's complexity limit, which also reports a rejection to the listeners
     */
    public Instrumentation complexity(int maxComplexity, FieldComplexityCalculator calculator) {
        MeasurementFailures unmeasurable = new MeasurementFailures();
        return new MaxQueryComplexityInstrumentation(maxComplexity, calculator) {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                try {
                    return super.beginExecuteOperation(parameters, state);
                } catch (AbortExecutionException e) {
                    rejected(parameters.getExecutionContext(), "max-complexity", maxComplexity);
                    throw e;
                } catch (RuntimeException e) {
                    rejected(parameters.getExecutionContext(), "max-complexity", maxComplexity);
                    throw EnforcedLimits.unmeasured(unmeasurable, parameters, "max-complexity", e);
                }
            }
        };
    }

    private void measure(ExecutionContext context, FieldComplexityCalculator calculator) {
        int depth;
        long complexity;
        try {
            depth = depth(context);
            // graphql-java computes the complexity in an int, which a calculator can overflow: a negative value is reported as 0
            complexity = Math.max(0, complexity(context, calculator));
        } catch (RuntimeException e) {
            failed(e);
            return;
        }
        measured(context, depth, complexity);
    }

    /**
     * Tells the listeners what an operation measured.
     *
     * @param context    the operation
     * @param depth      its depth
     * @param complexity its complexity
     */
    void measured(ExecutionContext context, int depth, long complexity) {
        String name = context.getOperationDefinition().getName();
        for (GraphQLProtectionListener listener : listeners) {
            try {
                listener.measured(context.getExecutionInput(), name, depth, complexity);
            } catch (RuntimeException e) {
                warn("GraphQLProtectionListener " + listener.getClass().getName() + " failed in measured and is ignored", e);
            }
        }
    }

    /**
     * An operation that could not be measured: the listeners are not called for it.
     *
     * @param e why
     */
    void failed(RuntimeException e) {
        warn("GraphQL protection measurement failed, so the listeners were not called for this operation", e);
    }

    /**
     * The first failure of each kind is logged with its stack trace. Later failures of that kind are logged as one line, at
     * most once a minute, with the number of failures that the line stands for, so a failure on every request does not flood
     * the log. The clock is {@code System.nanoTime()}: the library injects none here.
     */
    private void warn(String what, RuntimeException e) {
        Failure failure = failures.computeIfAbsent(what, key -> new Failure());
        boolean first;
        long suppressed;
        synchronized (failure) {
            long now = System.nanoTime();
            if (failure.logged && now - failure.lastNanos < LOG_INTERVAL_NANOS) {
                failure.suppressed++;
                return;
            }
            first = !failure.logged;
            suppressed = failure.suppressed;
            failure.logged = true;
            failure.lastNanos = now;
            failure.suppressed = 0;
        }
        if (first) {
            LOG.warn(what + "; later failures of this kind are logged as one line, at most once a minute", e);
        } else {
            LOG.warn("{} ({} more since the last line): {}", what, suppressed, e.toString());
        }
    }

    /**
     * Tells the listeners that an enforced limit rejects an operation.
     *
     * @param context the operation
     * @param limit   the name of the limit
     * @param max     its value
     */
    void rejected(ExecutionContext context, String limit, int max) {
        String name = context.getOperationDefinition().getName();
        for (GraphQLProtectionListener listener : listeners) {
            try {
                listener.rejected(context.getExecutionInput(), name, limit, max);
            } catch (RuntimeException e) {
                warn("GraphQLProtectionListener " + listener.getClass().getName() + " failed in rejected and is ignored", e);
            }
        }
    }

    /** The traversal of {@code MaxQueryDepthInstrumentation}: the longest chain of fields, fragments expanded. */
    private static int depth(ExecutionContext context) {
        QueryTraverser traverser = QueryTraverser.newQueryTraverser()
                .schema(context.getGraphQLSchema())
                .document(context.getDocument())
                .operationName(context.getExecutionInput().getOperationName())
                .coercedVariables(context.getCoercedVariables())
                .build();
        return traverser.reducePreOrder((environment, depth) -> Math.max(pathLength(environment.getParentEnvironment()), depth), 0);
    }

    private static int pathLength(QueryVisitorFieldEnvironment parent) {
        int length = 1;
        for (QueryVisitorFieldEnvironment environment = parent; environment != null; environment = environment.getParentEnvironment()) {
            length++;
        }
        return length;
    }

    private static int complexity(ExecutionContext context, FieldComplexityCalculator calculator) {
        return QueryComplexityCalculator.newCalculator()
                .fieldComplexityCalculator(calculator)
                .schema(context.getGraphQLSchema())
                .document(context.getDocument())
                .operationName(context.getExecutionInput().getOperationName())
                .variables(context.getCoercedVariables())
                .build()
                .calculate();
    }

    /** The state of one kind of failure; guarded by its own monitor, which is held only to read and update the three fields. */
    private static final class Failure {
        private boolean logged;
        private long lastNanos;
        private long suppressed;
    }
}
