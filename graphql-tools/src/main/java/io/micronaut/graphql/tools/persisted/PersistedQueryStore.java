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
package io.micronaut.graphql.tools.persisted;

import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;

/**
 * The store of persisted queries, by the SHA-256 hash of their text. The library reads it for a request that carries
 * {@code extensions.persistedQuery} when {@code micronaut.graphql.tools.persisted-queries.mode} is {@code apq} or
 * {@code allow-list}. An application declares a bean of this type to keep the queries somewhere else than the memory of one
 * instance, for example in a shared cache or a database; the library's default store (bounded, in memory) is used when there is
 * no such bean.
 *
 * <p>The hash is always 64 lower-case hexadecimal digits: the library lower-cases what the client sends before it calls the
 * store, so a store compares with {@code equals}.</p>
 *
 * <p>Both methods run on the thread that prepares the operation, which is a worker of the execution executor
 * ({@code micronaut.graphql.tools.execution.executor}) inside the propagated context of the request, so an implementation may
 * block. With the executor {@code none} that is the thread that received the request. An exception from either method is
 * logged, and the operation is answered with the generic {@code INTERNAL_ERROR}. The implementation must be safe for
 * concurrent calls.</p>
 *
 * <p>The type is experimental: {@link #find} returns the text directly, with no expiry and no asynchronous form, and the
 * methods may change to add them.</p>
 */
@Experimental
public interface PersistedQueryStore {

    /**
     * @param hash the SHA-256 of the UTF-8 text of the query, as 64 lower-case hexadecimal digits
     * @return the text of the query, or {@code null} when the store does not know the hash
     */
    @Nullable
    String find(@NonNull String hash);

    /**
     * Remembers a query. In {@code apq} mode the library calls it once the text has been checked against the hash and is not
     * longer than {@code micronaut.graphql.tools.persisted-queries.max-query-length}; in {@code allow-list} mode it never
     * calls it. A store may drop an entry at any time (a bounded store does), and the client then sends the text again. The
     * default does nothing, which suits a store of an allow-list.
     *
     * @param hash  the SHA-256 of the UTF-8 text of the query, as 64 lower-case hexadecimal digits
     * @param query the text of the query
     */
    default void put(@NonNull String hash, @NonNull String query) {
    }

}
