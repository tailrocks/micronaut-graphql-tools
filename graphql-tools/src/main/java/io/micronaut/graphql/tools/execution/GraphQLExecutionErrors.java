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
 * <p>An operation-level failure is a response with one error and {@code data} of {@code null}: {@link #EXECUTION_TIMEOUT},
 * {@link #EXECUTION_REJECTED} and {@link #EXECUTION_CANCELLED}. Over HTTP the first two can have their own status (see the
 * {@code micronaut.graphql.tools.http.execution-timeout-status} and
 * {@code micronaut.graphql.tools.http.execution-rejected-status} options of the guide). A WebSocket operation has no status.</p>
 *
 * <p>The class does not hold every code of the library. It leaves out the codes of a resolver's arguments and context
 * ({@code INPUT_CONVERSION_FAILED}, {@code CONSTRAINT_VIOLATION}, {@code HTTP_RESPONSE_UNAVAILABLE},
 * {@code CONTEXT_VALUE_ABSENT}, {@code CONTEXT_VALUE_AMBIGUOUS}), of data loaders ({@code DATA_LOADER_UNAVAILABLE},
 * {@code SHARED_CACHE_PARTITION_UNAVAILABLE}), of the transport ({@code METHOD_NOT_ALLOWED}) and of the security and upload
 * modules ({@code UNAUTHENTICATED}, {@code FORBIDDEN}, {@code INVALID_MULTIPART_REQUEST}).</p>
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
     * The generic error of an exception that no mapper handled, or of a failure of a context contributor: {@value}.
     */
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    /**
     * A field did not complete within its configured field timeout: {@value}.
     */
    public static final String FIELD_TIMEOUT = "FIELD_TIMEOUT";

    private GraphQLExecutionErrors() {
    }

}
