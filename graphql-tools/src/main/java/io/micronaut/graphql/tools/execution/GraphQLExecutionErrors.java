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
 * The values of {@code extensions.code} that the library's execution puts on an error of its own: the public error codes
 * of a failure of the operation as a whole, and the two codes of the generic and the field-level failures. The value of
 * a constant is the string that a client reads, so it never changes in a minor release; a minor release may add a
 * constant.
 *
 * <p>An operation-level failure is a response with one error and no result of any field: {@link #EXECUTION_TIMEOUT},
 * {@link #EXECUTION_REJECTED} and {@link #EXECUTION_CANCELLED}. Over HTTP the first two can have their own status (see the
 * {@code micronaut.graphql.tools.http.execution-timeout-status} and
 * {@code micronaut.graphql.tools.http.execution-rejected-status} options of the guide).</p>
 *
 * <p>The four {@code PERSISTED_QUERY_*} codes are request errors of the optional persisted-query modes: one error and no
 * {@code data} entry, because the operation did not start.</p>
 */
public final class GraphQLExecutionErrors {

    /**
     * The operation did not finish within {@code micronaut.graphql.tools.execution.timeout}: {@value}.
     */
    public static final String EXECUTION_TIMEOUT = "EXECUTION_TIMEOUT";

    /**
     * The executor that runs the operations rejected the operation, for example a bounded pool that is full: {@value}.
     */
    public static final String EXECUTION_REJECTED = "EXECUTION_REJECTED";

    /**
     * The operation was cancelled before it started, because the client had gone away: {@value}.
     */
    public static final String EXECUTION_CANCELLED = "EXECUTION_CANCELLED";

    /**
     * The generic error of an exception that no mapper handled, or of a failure of a context contributor or an execution input contributor: {@value}.
     */
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    /**
     * A field did not complete within its configured field timeout: {@value}.
     */
    public static final String FIELD_TIMEOUT = "FIELD_TIMEOUT";

    /**
     * A persisted-query request has a hash that the store does not know and no text ({@code apq} mode): the client sends the
     * text and the hash again: {@value}.
     */
    public static final String PERSISTED_QUERY_NOT_FOUND = "PERSISTED_QUERY_NOT_FOUND";

    /**
     * The {@code persistedQuery} extension has a version other than {@code 1}, or a hash that is not 64 hexadecimal digits: {@value}.
     */
    public static final String PERSISTED_QUERY_NOT_SUPPORTED = "PERSISTED_QUERY_NOT_SUPPORTED";

    /**
     * The text of a persisted-query request does not have the SHA-256 hash that the request names; nothing was stored: {@value}.
     */
    public static final String PERSISTED_QUERY_HASH_MISMATCH = "PERSISTED_QUERY_HASH_MISMATCH";

    /**
     * The {@code allow-list} mode does not run this request: its hash is not in the store, or it has no hash, or its text is not
     * the stored one: {@value}.
     */
    public static final String PERSISTED_QUERY_NOT_ALLOWED = "PERSISTED_QUERY_NOT_ALLOWED";

    private GraphQLExecutionErrors() {
    }

}
