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
package io.micronaut.graphql.tools.micrometer.internal;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micronaut.configuration.metrics.annotation.RequiresMetrics;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.condition.Condition;
import io.micronaut.context.condition.ConditionContext;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener;
import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement;
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics;
import jakarta.inject.Singleton;
import io.micronaut.core.annotation.Nullable;

/** {@code query-cost.enabled}: the measured depth and complexity of operations, and what the limits refused. */
@Internal
@Singleton
@RequiresMetrics
@Requires(classes = {MeterRegistry.class, GraphQLProtectionListener.class})
@Requires(property = GraphQLMetricsConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
// no bean unless asked for: any listener bean makes the engine measure every operation
@Requires(condition = MicrometerQueryCost.SwitchedOn.class)
final class MicrometerQueryCost implements GraphQLProtectionListener {

    private final MeterRegistry registry;
    private final OperationNames operations;

    MicrometerQueryCost(MeterRegistry registry, GraphQLMetricsConfiguration configuration) {
        this.registry = registry;
        this.operations = new OperationNames(configuration.getMaxOperations());
    }

    @Override
    public void onMeasured(GraphQLProtectionMeasurement measurement) {
        String operation = operations.tag(measurement.operationName());
        if (measurement.depthExceeded() && !measurement.depthObserveOnly()) {
            rejected(operation, "depth");
        } else if (measurement.complexityExceeded() && !measurement.complexityObserveOnly()) {
            rejected(operation, "complexity");
        } else {
            record("graphql.query.depth", operation, measurement.depth());
            record("graphql.query.complexity", operation, measurement.complexity());
        }
    }

    private void record(String name, String operation, @Nullable Integer measured) {
        if (measured != null) {
            DistributionSummary.builder(name).tag(GraphQLMetrics.OPERATION_TAG, operation).register(registry).record(measured);
        }
    }

    private void rejected(String operation, String limit) {
        Counter.builder("graphql.query.rejected").tag(GraphQLMetrics.OPERATION_TAG, operation).tag("limit", limit)
                .register(registry).increment();
    }

    /** Reads the bound boolean, so that every word that the configuration reads as true switches the meters on. */
    static final class SwitchedOn implements Condition {
        @Override
        public boolean matches(ConditionContext context) {
            return context.getBeanContext().getBean(GraphQLMetricsConfiguration.class).getQueryCost().isEnabled();
        }
    }
}
