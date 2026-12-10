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

import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/** Combines what the {@link BatchObserver} beans return for one loader into the one handle that the loader keeps. */
@Internal
public final class BatchHandles {

    private BatchHandles() {
    }

    /**
     * @param loader    the name of the loader
     * @param observers the observer beans, at least one
     * @return the handle of the loader: the one of the only observer, or all of them nested in bean order
     */
    public static BatchObserver.Handle of(String loader, List<BatchObserver> observers) {
        BatchObserver.Handle[] handles = new BatchObserver.Handle[observers.size()];
        for (int i = 0; i < handles.length; i++) {
            handles[i] = observers.get(i).forLoader(loader);
        }
        return handles.length == 1 ? handles[0] : new Nested(handles);
    }

    private record Nested(BatchObserver.Handle[] handles) implements BatchObserver.Handle {

        @Override
        public <T> CompletionStage<T> observe(Supplier<CompletionStage<T>> batch) {
            Supplier<CompletionStage<T>> next = batch;
            for (int i = handles.length - 1; i >= 0; i--) {
                BatchObserver.Handle handle = handles[i];
                Supplier<CompletionStage<T>> inner = next;
                next = () -> handle.observe(inner);
            }
            return next.get();
        }
    }

}
