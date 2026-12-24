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
package io.micronaut.graphql.tools.internal.execution.shared;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import org.dataloader.Try;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/**
 * What the executions of an application share for one batch loader: the answer to the keys of a batch call, and the way to drop them.
 * It sits behind the batch function of the per-execution {@code DataLoader}. {@link LruSharedLoaderStore} keeps the values in memory
 * and {@link ValueCacheSharedLoaderStore} keeps them in a {@code ValueCache} of the application. Both keep the loads in progress
 * apart from the values, so that executions that ask for one key while it is loading wait for that one load.
 *
 * @param <K> the key type, with a stable {@code equals} and {@code hashCode}
 * @param <V> the value type, shared by reference between executions
 */
@Internal
public interface SharedLoaderStore<K, V> {

    /** @return the name of the loader */
    String name();

    /**
     * Resolves the keys of one batch call.
     *
     * @param keys   the keys of the call, in order, duplicates allowed, never null
     * @param loader loads the keys that this call owns, in the order they were given; it may throw and may return null
     * @return the value of each distinct key, a map with an entry (possibly null) for every key
     */
    CompletionStage<Map<K, V>> resolve(List<K> keys, Function<List<K>, CompletionStage<Map<K, V>>> loader);

    /**
     * Drops the keys, and detaches the load of each that is in progress, so that this load stores nothing.
     *
     * @param loaderKeys  the keys as the batch loader receives them
     * @param loaderKeyOf the key of the batch loader that a key of this store stands for; a store whose keys are the loader keys
     *                    ignores it
     */
    void invalidateKeys(Set<?> loaderKeys, Function<? super K, ?> loaderKeyOf);

    /** Drops every key, and detaches every load in progress. */
    void invalidateAll();

    /**
     * Whether a value of a batch result is one that a later call can be answered with. java-dataloader takes a
     * {@code Throwable} and a failed {@code Try} in a result for the failure of that one key.
     *
     * @param value the value of a key, or null when the result has none
     * @return false for null and for a failure
     */
    static boolean cacheable(@Nullable Object value) {
        return value != null && !(value instanceof Throwable) && !(value instanceof Try<?> attempt && attempt.isFailure());
    }

    /**
     * @param failure a failure of a stage
     * @return the failure without the wrappers that a stage adds
     */
    static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof java.util.concurrent.CompletionException || current instanceof java.util.concurrent.ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }
}
