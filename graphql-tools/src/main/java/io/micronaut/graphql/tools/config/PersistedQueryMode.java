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
package io.micronaut.graphql.tools.config;

/**
 * What the library does with a persisted-query request, as the value of
 * {@code micronaut.graphql.tools.persisted-queries.mode}.
 */
public enum PersistedQueryMode {

    /**
     * No persisted queries: {@code extensions.persistedQuery} is not read, and the request path has no extra work. The default.
     */
    OFF,

    /**
     * Automatic persisted queries: a request with a hash and no text is answered from the store or with
     * {@code PERSISTED_QUERY_NOT_FOUND}; a request with a hash and the text is verified and stored. A request without a
     * persisted-query extension runs as it does with {@link #OFF}.
     */
    APQ,

    /**
     * Trusted documents: only a query whose hash is in the store runs, and the library never writes to the store. Every
     * other request, also one with a valid text and no hash, is answered with {@code PERSISTED_QUERY_NOT_ALLOWED}.
     */
    ALLOW_LIST

}
