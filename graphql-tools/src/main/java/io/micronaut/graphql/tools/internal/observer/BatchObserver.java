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
package io.micronaut.graphql.tools.internal.observer;

import io.micronaut.core.annotation.Internal;

import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * Observes the batches of the batch loader beans: the Micrometer module times them and the OpenTelemetry module gives each a
 * span. The library asks each observer for one {@link Handle} per loader when the loader table is built, and only when
 * {@code micronaut.graphql.tools.execution.data-loader-timing} is true. Without that key no handle exists and a batch runs
 * exactly as it does without observers.
 */
@Internal
public interface BatchObserver {

    /**
     * Called once for each loader, at startup.
     *
     * @param loader the name of the batch loader bean
     * @return what observes the batches of that loader
     */
    Handle forLoader(String loader);

    /** Observes the batches of one loader. */
    interface Handle {

        /**
         * Runs one batch. The batch function runs inside this call, on the calling thread, in the propagated context of the
         * execution, and the returned stage completes when the values of the batch are ready: the observer ends its measurement
         * then. An exception that the supplier throws, or a stage that fails, is recorded and passed on unchanged.
         *
         * @param batch the batch function
         * @param <T>   the type of the result of the batch
         * @return the stage that the supplier returned, or a stage that completes with the same result
         */
        <T> CompletionStage<T> observe(Supplier<CompletionStage<T>> batch);
    }

}
