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

import graphql.ExecutionResult;
import graphql.GraphQLContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import io.micronaut.configuration.metrics.annotation.RequiresMetrics;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.execution.DataLoaderBatchStatistics;
import io.micronaut.graphql.tools.execution.GraphQLRequestObserver;
import io.micronaut.graphql.tools.internal.observer.FailureLog;
import io.micronaut.graphql.tools.micrometer.GraphQLMeterTags;
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Records the request timer and the DataLoader batch counters in the application's {@link MeterRegistry}. A tag contributor
 * that throws loses its own tags, and a registry that rejects the timer loses the timer of that request; neither stops the
 * DataLoader counters. The stack trace of a failure that repeats on every request is logged once for each contributor class or
 * exception class; the later failures log one line.
 */
@Internal
@Singleton
@RequiresMetrics
@Requires(classes = {MeterRegistry.class, GraphQLRequestObserver.class})
@Requires(property = GraphQLMetricsConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class MicrometerObserver implements GraphQLRequestObserver {

    private static final Logger LOG = LoggerFactory.getLogger(MicrometerObserver.class);

    private final MeterRegistry registry;
    private final OperationNames operations;
    private final GraphQLMeterTags[] contributors;
    private final FailureLog failures = new FailureLog(LOG);

    MicrometerObserver(MeterRegistry registry, GraphQLMetricsConfiguration configuration, List<GraphQLMeterTags> contributors) {
        this.registry = registry;
        this.contributors = contributors.toArray(new GraphQLMeterTags[0]);
        this.operations = new OperationNames(configuration.getMaxOperations());
    }

    @Override
    public Object start(GraphQLContext context) {
        return Timer.start(registry);
    }

    @Override
    public void end(Object token, @Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                    @Nullable Throwable failure, GraphQLContext context) {
        boolean failed = failure != null || result == null || !result.getErrors().isEmpty();
        String operation = operations.tag(operationName);
        String outcome = failed ? GraphQLMetrics.ERROR : GraphQLMetrics.SUCCESS;
        try {
            Timer timer = contributors.length == 0
                    ? registry.timer(GraphQLMetrics.REQUEST_TIMER, GraphQLMetrics.OPERATION_TAG, operation, GraphQLMetrics.OUTCOME_TAG, outcome)
                    : registry.timer(GraphQLMetrics.REQUEST_TIMER, tags(operation, outcome, operationName, operationType, result, context));
            ((Timer.Sample) token).stop(timer);
        } catch (Throwable e) {
            failures.warn("timer " + e.getClass().getName(),
                    "The registry rejected the " + GraphQLMetrics.REQUEST_TIMER + " timer of a request; the request is not affected", e);
        }
        DataLoaderBatchStatistics batches = DataLoaderBatchStatistics.of(context);
        if (batches != null) {
            for (Map.Entry<String, DataLoaderBatchStatistics.Counts> entry : batches.getCounts().entrySet()) {
                count(GraphQLMetrics.DATA_LOADER_BATCHES, entry.getKey(), entry.getValue().batches());
                count(GraphQLMetrics.DATA_LOADER_BATCH_KEYS, entry.getKey(), entry.getValue().keys());
            }
        }
    }

    /**
     * The tags of the contributors, then the built-in ones: a later tag replaces an earlier one of the same key. A contributor
     * that throws, or returns a null tag, adds none of its tags.
     */
    private Tags tags(String operation, String outcome, @Nullable String operationName, @Nullable String operationType,
                      @Nullable ExecutionResult result, GraphQLContext context) {
        Tags tags = Tags.empty();
        for (GraphQLMeterTags contributor : contributors) {
            try {
                tags = tags.and(checked(contributor.tags(operationName, operationType, result, context)));
            } catch (Throwable e) {
                String name = contributor.getClass().getName();
                failures.warn("tags " + name, "The meter tags of " + name + " threw or returned an invalid tag; its tags are left out of the "
                        + GraphQLMetrics.REQUEST_TIMER + " timer of this request", e);
            }
        }
        return tags.and(GraphQLMetrics.OPERATION_TAG, operation, GraphQLMetrics.OUTCOME_TAG, outcome);
    }

    /** Every tag of one contributor, or an exception: {@link Tags#and} accepts a null element without reading it. */
    private static List<Tag> checked(Iterable<Tag> contributed) {
        List<Tag> checked = new ArrayList<>();
        for (Tag tag : contributed) {
            if (tag == null || tag.getKey() == null || tag.getValue() == null) {
                throw new IllegalArgumentException("A tag, its key or its value is null");
            }
            checked.add(tag);
        }
        return checked;
    }

    private void count(String meter, String loader, long amount) {
        Counter.builder(meter).tag(GraphQLMetrics.LOADER_TAG, loader).register(registry).increment(amount);
    }

}
