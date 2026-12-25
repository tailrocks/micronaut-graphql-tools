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
package io.micronaut.graphql.tools.customizer;

import graphql.GraphQLError;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;

import java.util.List;

/**
 * Changes the final list of errors of a response, whatever raised them: an exception of a resolver (after the
 * {@link io.micronaut.graphql.tools.error.GraphQLExceptionMapper mappers}), a validation error, a syntax error, a
 * rejected operation. It is the place for what concerns every error: a correlation id in the extensions, translated
 * messages, dropping an error.
 *
 * <p>Every bean of this type is called once for each result of an operation that has at least one error (over a WebSocket
 * also for each such event of a subscription, and over {@code graphql-transport-ws} also for a publisher that fails and for
 * an operation past {@code graphql-ws.max-operations}), lowest order first
 * ({@link io.micronaut.core.annotation.Order @Order} on the class, or {@link io.micronaut.core.order.Ordered}); each gets the
 * list that the previous one returned. A result without an error never calls it. A customizer that throws is logged at ERROR
 * and skipped: the list stays as it was.</p>
 *
 * <p>The library calls {@link #customize(List, GraphQLExecutionRequest)}, which also gets the request that the errors belong to:
 * the transport request, the operation name and the locale. Its default calls {@link #customize(List)}, so a customizer that
 * implements only the latter keeps working; implement the former to map or redact errors per request.</p>
 *
 * <p>Thread: with an executor for the operations ({@code micronaut.graphql.tools.execution.executor}, the default) a
 * customizer runs on a thread that may block, so never on an event loop thread: the thread that completes the operation,
 * or one of that executor. With {@code executor: none} it runs on the thread that has the result, which can be an event
 * loop thread, and must not block there.</p>
 *
 * <p>Implement {@link io.micronaut.core.order.Ordered} or use {@code @Order}; lower runs first.</p>
 */
@FunctionalInterface
public interface GraphQLErrorsCustomizer {

    /**
     * @param errors the errors of the response, never empty; do not modify the list
     * @return the errors to send; an empty list sends a response without {@code errors} and ends the chain: no later customizer is called
     */
    @NonNull
    List<GraphQLError> customize(@NonNull List<GraphQLError> errors);

    /**
     * The form that the library calls. Override it to read the request of the errors; the default ignores the request and calls
     * {@link #customize(List)}.
     *
     * @param errors  the errors of the response, never empty; do not modify the list
     * @param request the request that the errors belong to: {@link GraphQLExecutionRequest#getHttpRequest()} is the HTTP request,
     *                the upgrade request of a WebSocket connection, or {@code null} for a direct call; the operation name and the
     *                locale are those of {@link GraphQLExecutionRequest#getExecutionInput()}, as the
     *                {@link io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor contributors} left it, or as the
     *                library built it when the operation ended before that (a rejected, cancelled or timed-out operation)
     * @return the errors to send; an empty list sends a response without {@code errors} and ends the chain: no later customizer is called
     */
    @NonNull
    default List<GraphQLError> customize(@NonNull List<GraphQLError> errors, @NonNull GraphQLExecutionRequest request) {
        return customize(errors);
    }

}
