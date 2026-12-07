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
package io.micronaut.graphql.tools.execution;

/**
 * Observes the cache that executions share for a batch loader (see {@code micronaut.graphql.tools.execution.shared-data-loaders}).
 * Register a bean of this type to count hits, misses, coalesced loads and evictions, for example as metrics. Every method has an
 * empty default.
 *
 * <p>The methods run on the thread that calls the batch function or completes a load, never under a lock of the cache, and must
 * not block. An exception that a method throws is ignored, so that a faulty listener cannot fail a load.</p>
 */
public interface GraphQLSharedLoaderListener {

    /**
     * A batch call has looked up its keys in the shared cache. A key that occurs twice in the call counts once.
     *
     * @param loader    the name of the loader
     * @param hits      the keys that the cache held
     * @param coalesced the keys that another execution is loading now, so this call waits for that load
     * @param misses    the keys that this call loads with the batch function of the loader
     */
    default void lookup(String loader, int hits, int coalesced, int misses) {
    }

    /**
     * Entries left the cache because it was over its maximum size.
     *
     * @param loader the name of the loader
     * @param count  the number of entries
     */
    default void evicted(String loader, int count) {
    }

    /**
     * Entries were dropped because their time to live had passed.
     *
     * @param loader the name of the loader
     * @param count  the number of entries
     */
    default void expired(String loader, int count) {
    }

}
