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

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micronaut.configuration.metrics.annotation.RequiresMetrics;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics;
import jakarta.inject.Singleton;

import java.util.Locale;

/**
 * Records the timer of a GraphQL client call when the client module is present.
 */
@Internal
@Singleton
@RequiresMetrics
@Requires(classes = {MeterRegistry.class, GraphQLClientObserver.class})
@Requires(beans = MeterRegistry.class)
@Requires(property = GraphQLMetricsConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class MicrometerClientObserver implements GraphQLClientObserver {

    private final MeterRegistry registry;
    private final OperationNames operations;

    MicrometerClientObserver(MeterRegistry registry, GraphQLMetricsConfiguration configuration) {
        this.registry = registry;
        this.operations = new OperationNames(configuration.getMaxOperations());
    }

    @Override
    public Object start(@Nullable String operationName, OperationType operationType) {
        return Timer.start(registry);
    }

    @Override
    public void end(Object token, @Nullable String operationName, OperationType operationType, GraphQLClientOutcome outcome) {
        ((Timer.Sample) token).stop(registry.timer(GraphQLMetrics.CLIENT_REQUEST_TIMER,
                GraphQLMetrics.OPERATION_TAG, operations.tag(operationName),
                GraphQLMetrics.OPERATION_TYPE_TAG, operationType.name().toLowerCase(Locale.ROOT),
                GraphQLMetrics.OUTCOME_TAG, outcome == GraphQLClientOutcome.ERROR ? GraphQLMetrics.ERROR : GraphQLMetrics.SUCCESS));
    }
}
