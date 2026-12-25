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
import graphql.analysis.QueryComplexityCalculator;
import graphql.analysis.QueryTraverser;
import graphql.analysis.QueryVisitorFieldEnvironment;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.Instrumentation;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ProtectionConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener;
import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.TimeUnit;

/**
 * The {@link GraphQLProtectionListener} beans of the library's {@code GraphQL} bean. The library creates this class only when
 * at least one listener bean exists, so an application without a listener has none of it on the request path.
 *
 * <p>With {@code count-fragments: expanded}, {@link ExpandedLimits} counts and hands the measurement over. With
 * {@code deduplicated}, {@link #measuring} measures every executed operation with graphql-java's own counting (the traversal
 * that {@code MaxQueryDepthInstrumentation} makes, and {@code QueryComplexityCalculator}, which
 * {@code MaxQueryComplexityInstrumentation} uses, with the same {@link FieldComplexityCalculator}). That is two traversals,
 * one for each number, because graphql-java computes the complexity inside its own calculator.</p>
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
     * @param protection the settings
     * @param calculator the complexity calculator of the limit
     * @return an instrumentation that reports the depth and the complexity of every executed operation; install it before the
     * limits, so that a rejected operation is measured too
     */
    public Instrumentation measuring(ProtectionConfiguration protection, FieldComplexityCalculator calculator) {
        return new SimplePerformantInstrumentation() {
            @Override
            public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                                  InstrumentationState state) {
                ExecutionContext context = parameters.getExecutionContext();
                Integer depth = null;
                Integer complexity = null;
                try {
                    depth = depth(context);
                } catch (RuntimeException e) {
                    failed(e);
                }
                try {
                    // graphql-java computes the complexity in an int, which a calculator can overflow: a negative value is reported as 0
                    complexity = Math.max(0, complexity(context, calculator));
                } catch (RuntimeException e) {
                    failed(e);
                }
                measured(Measurement.of(protection, context, depth, complexity));
                return SimpleInstrumentationContext.noOp();
            }
        };
    }

    /**
     * Tells the listeners what an operation measured.
     *
     * @param measurement the measurement
     */
    void measured(GraphQLProtectionMeasurement measurement) {
        for (GraphQLProtectionListener listener : listeners) {
            try {
                listener.onMeasured(measurement);
            } catch (Throwable e) {
                // errors too, as for the request observers, and checked exceptions, which Kotlin and Groovy can throw through this method
                warn("GraphQLProtectionListener " + listener.getClass().getName() + " failed and is ignored", e);
            }
        }
    }

    /**
     * A number of an operation could not be measured, so the listeners get none.
     *
     * @param e why
     */
    void failed(RuntimeException e) {
        warn("GraphQL protection measurement failed, so the listeners get no value for it", e);
    }

    /**
     * The first failure of each kind is logged with its stack trace. Later failures of that kind are logged as one line, at
     * most once a minute, with the number of failures that the line stands for, so a failure on every request does not flood
     * the log. The clock is {@code System.nanoTime()}: the library injects none here.
     */
    private void warn(String what, Throwable e) {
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

    /** The traversal of {@code MaxQueryDepthInstrumentation}: the longest chain of fields. */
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
