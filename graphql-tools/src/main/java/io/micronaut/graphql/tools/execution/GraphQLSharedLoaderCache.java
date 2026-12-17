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

import io.micronaut.core.annotation.NonNull;

import java.util.Collection;

/**
 * Drops entries of the cache that executions share for a batch loader (see
 * {@code micronaut.graphql.tools.execution.shared-data-loaders}), for data that changed outside any request. Inject the bean and
 * name the loader like the DataLoader page does: the {@code @Named} qualifier, or the class name with a lower-case first letter.
 *
 * <p>Every method is safe to call from any thread, including a message listener, but the calls for a loader with {@code value-cache}
 * block on the application's cache, so never call them on an event loop thread. A call from a continuation of a load of the same
 * loader works, but it blocks that thread until the cache has finished: the cache must complete its futures on another thread. A
 * method fails with an {@link IllegalArgumentException} that names the loader and lists the loaders that exist when the name is unknown, or when the
 * loader has no shared cache. The per-execution caches of executions in flight are not touched. A load that is in progress while
 * its key is dropped does not store its result: the executions that already wait for it still get that result, and the next load
 * of the key calls the batch function again. For a loader with the {@code partitioned} scope, a key is dropped in every
 * partition.</p>
 *
 * <p>For a loader whose entry sets {@code value-cache}, the store is the application's {@code ValueCache}: each call also deletes the
 * keys in that cache (or clears it, for {@code invalidateAll}) and returns only when the cache has finished, so it blocks on the
 * cache and must not run on an event loop thread. A {@code ValueCache} that fails a delete or a clear makes the call fail with an
 * {@link IllegalStateException}, because stale values may remain. Invalidate through this bean rather than by calling the cache
 * directly, which cannot detach a load that is in progress.</p>
 */
public interface GraphQLSharedLoaderCache {

    /**
     * Drops one key. A {@code Collection} argument selects {@link #invalidate(String, Collection)}, which drops each element: a loader
     * whose own key type is a collection cannot drop a key with this method, because the overload for several keys wins.
     *
     * @param loader the name of the loader
     * @param key    the key, as the batch loader receives it
     * @throws IllegalArgumentException when the loader is unknown or not shared
     * @throws IllegalStateException    when the {@code ValueCache} of the loader fails to delete, or cannot delete
     */
    void invalidate(@NonNull String loader, @NonNull Object key);

    /**
     * Drops several keys.
     *
     * @param loader the name of the loader
     * @param keys   the keys, as the batch loader receives them
     * @throws IllegalArgumentException when the loader is unknown or not shared
     * @throws IllegalStateException    when the {@code ValueCache} of the loader fails to delete, or cannot delete
     */
    void invalidate(@NonNull String loader, @NonNull Collection<?> keys);

    /**
     * Drops every key of one loader. The caches of other loaders stay.
     *
     * @param loader the name of the loader
     * @throws IllegalArgumentException when the loader is unknown or not shared
     * @throws IllegalStateException    when the {@code ValueCache} of the loader fails to clear, or cannot clear
     */
    void invalidateAll(@NonNull String loader);

    /**
     * Drops every key of every shared loader. The loaders are emptied one after the other, so the call is not atomic across loaders. A
     * loader whose {@code ValueCache} fails does not stop the others; the first failure is thrown at the end.
     *
     * @throws IllegalStateException when the {@code ValueCache} of a loader fails to clear, or cannot clear
     */
    void invalidateAll();

}
