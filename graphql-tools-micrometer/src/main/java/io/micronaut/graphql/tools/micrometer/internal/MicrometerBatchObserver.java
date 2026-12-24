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
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.internal.observer.BatchObserver;
import io.micronaut.graphql.tools.micrometer.GraphQLMetrics;
import jakarta.inject.Singleton;

import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * Times the batches of the batch loader beans. The two timers of a loader (success and error) are registered once, when the
 * loader table is built; a batch only starts a sample and stops it when its result is ready.
 */
@Internal
@Singleton
@RequiresMetrics
@Requires(classes = {MeterRegistry.class, BatchObserver.class})
@Requires(property = GraphQLMetricsConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class MicrometerBatchObserver implements BatchObserver {

    private final MeterRegistry registry;

    MicrometerBatchObserver(MeterRegistry registry) {
        this.registry = registry;
    }

    @Override
    public Handle forLoader(String loader) {
        return new Timed(registry, timer(loader, GraphQLMetrics.SUCCESS), timer(loader, GraphQLMetrics.ERROR));
    }

    private Timer timer(String loader, String outcome) {
        return Timer.builder(GraphQLMetrics.DATA_LOADER_BATCH_DURATION)
                .tag(GraphQLMetrics.LOADER_TAG, loader).tag(GraphQLMetrics.OUTCOME_TAG, outcome).register(registry);
    }

    private record Timed(MeterRegistry registry, Timer success, Timer error) implements Handle {

        @Override
        public <T> CompletionStage<T> observe(Supplier<CompletionStage<T>> batch) {
            Timer.Sample sample = Timer.start(registry);
            CompletionStage<T> stage;
            try {
                stage = batch.get();
            } catch (RuntimeException | Error e) {
                sample.stop(error);
                throw e;
            }
            return stage.whenComplete((value, failure) -> sample.stop(failure == null ? success : error));
        }
    }

}
