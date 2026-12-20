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

import graphql.ExecutionInput;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;

/**
 * Observes what the depth and complexity limits measure, so that a limit can be chosen from metrics and so that rejections
 * can be counted. Register a bean of this type; every bean is called, in bean order. Every method has an empty default.
 *
 * <p>With no bean of this type the library does nothing here: it installs no instrumentation and the request path has no
 * extra work and no extra allocation. With one or more beans each executed operation is measured once more, a traversal of
 * the selection for each number, with the same counting as the limits (graphql-java's own, with the application's
 * {@code FieldComplexityCalculator} bean when there is one; it runs once for each field in the measurement and once more in
 * the complexity limit), so the cost is paid only by an application that asks for the numbers. The measurement does not depend on a limit: it happens with {@code max-depth} and {@code max-complexity} at
 * {@code 0}, so the numbers exist before the first limit is set.</p>
 *
 * <p>The methods run on the thread that executes the operation, before any resolver, and must not block. A runtime
 * exception that a method throws is logged at WARN (the first one of each kind with its stack trace, the later ones as one line, at most one a minute) and ignored: a faulty listener neither fails the operation nor turns a rejection into a
 * success. They are called for an operation that has parsed and validated; an operation that fails validation is not
 * measured.</p>
 *
 * <p>The listeners belong to the library's {@code GraphQL} bean. An application that provides its own {@code GraphQL} bean
 * gets none of these calls.</p>
 *
 * @since 2.0.0
 */
@Experimental
public interface GraphQLProtectionListener {

    /**
     * An operation has been measured, before the limits judge it, so a rejected operation is measured too. Called for every
     * executed operation, whether or not a limit is set and whether a limit enforces or only observes.
     *
     * @param input         the input of the execution
     * @param operationName the name of the operation that runs, or {@code null} for an anonymous operation. It is chosen by
     *                      the client: bound the number of distinct values before using it as a metric tag
     * @param depth         the deepest selection nesting, counted as the {@code max-depth} limit counts it
     * @param complexity    the complexity, counted as the {@code max-complexity} limit counts it. The value comes from
     *                      graphql-java's calculation, which is an {@code int}, so it is at most {@code Integer.MAX_VALUE}; a
     *                      negative value, which only a calculator that overflows can produce, is reported as {@code 0}
     */
    default void measured(@NonNull ExecutionInput input, @Nullable String operationName, int depth, long complexity) {
    }

    /**
     * An enforced limit has rejected an operation: no resolver runs and the response carries the limit's error. It is not
     * called for a limit in observe-only mode, which rejects nothing; use {@link #measured} to see what such an operation
     * measures.
     *
     * @param input         the input of the execution
     * @param operationName the name of the operation, or {@code null} for an anonymous operation
     * @param limit         the key of the limit that rejected, {@code max-depth} or {@code max-complexity}
     * @param max           the value of the limit
     */
    default void rejected(@NonNull ExecutionInput input, @Nullable String operationName, @NonNull String limit, int max) {
    }

}
