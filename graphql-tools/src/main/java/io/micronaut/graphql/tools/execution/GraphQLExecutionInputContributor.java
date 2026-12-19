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

/**
 * Sets what lives on the {@link ExecutionInput} itself: the locale, the execution id, the root object, the local context
 * and, on the graphql-java lines that still read it, the legacy context object. A {@link GraphQLContextContributor} can
 * only write the {@code GraphQLContext}; a {@code GraphQLExecutionInputCustomizer} runs on the subscribing thread, which is
 * the event loop for an HTTP request, and does not see the attributes of a WebSocket connection.
 *
 * <p>Every bean of this type is called once for each execution (one operation, also on a WebSocket connection), in the
 * order of {@link io.micronaut.core.annotation.Order @Order} on the bean class or of
 * {@link io.micronaut.core.order.Ordered#getOrder()}, lowest first, as for {@link GraphQLContextContributor}. Each one
 * receives the input that the previous one returned. The call is on the execution executor
 * (<code>micronaut.graphql.tools.execution.executor</code>), after every {@link GraphQLContextContributor}, inside the
 * propagated context of the request, on HTTP and on both WebSocket protocols alike, so a contributor may block and may use
 * request-scoped beans. When no bean exists, the library does nothing here.</p>
 *
 * <p>A contributor returns the input, usually {@code input.transform(builder -> builder.locale(locale))}: it keeps the
 * query, the operation name, the variables, the extensions, the {@code GraphQLContext} and the {@code DataLoaderRegistry}
 * as they are. Prefer it to a fresh {@code ExecutionInput.newExecutionInput()...}.</p>
 *
 * <p>A fresh input must carry the query, the operation name, the variables and the extensions itself: the library does not
 * copy them. Its {@code DataLoaderRegistry} is replaced by the library's one. When it has another {@code GraphQLContext},
 * the library copies into it the entries that the library's context holds at that moment and the fresh one lacks, so that
 * the values of the context contributors and the library's state survive. A value that the contributor put in a fresh
 * context under a key that the library's context also holds wins. The copy is a snapshot: a value that is written later to
 * the original context object (by a lazy supplier, or through a reference that a {@link GraphQLContextContributor} kept)
 * is not seen in the fresh one. Write context values in a {@link GraphQLContextContributor}, or use
 * {@code input.transform(...)}, which keeps the one context.</p>
 *
 * <p>A contributor that returns {@code null} is a bug: the operation is answered with the generic error described below, as
 * for an exception. To leave the input unchanged, return it.</p>
 *
 * <p>A contributor that rejects the operation throws a {@link graphql.GraphQLError} (for example
 * {@link graphql.GraphqlErrorException}): its error is the only error of the response and no resolver runs. Any other
 * exception is logged at ERROR and the response carries a generic error that does not leak its message.</p>
 */
@Experimental
@FunctionalInterface
public interface GraphQLExecutionInputContributor {

    /**
     * Returns the input of one execution, with what this contributor sets.
     *
     * @param input   the input of the execution, as the previous contributor left it
     * @param request a read-only view of the execution; its {@code getExecutionInput()} is {@code input}
     * @return the input to continue with, never {@code null}
     */
    @NonNull
    ExecutionInput contribute(@NonNull ExecutionInput input, @NonNull GraphQLExecutionRequest request);

}
