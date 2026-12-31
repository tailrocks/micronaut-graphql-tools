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
import graphql.GraphQLContext;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.propagation.PropagatedContextElement;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * A view of one execution, which a {@link GraphQLContextContributor}, a {@link GraphQLExecutionInputContributor} and a
 * {@link io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer#customize(java.util.List, GraphQLExecutionRequest) GraphQLErrorsCustomizer} receive, and which {@link #of} finds for code that has the {@link GraphQLContext} only, such as a
 * {@code GraphQLExecutionInputCustomizer}. It is the library's own
 * per-execution state: the library creates no extra object for it.
 */
public interface GraphQLExecutionRequest {

    /**
     * The execution that a context belongs to: the one of {@code ExecutionInput.getGraphQLContext()} in a
     * {@code GraphQLExecutionInputCustomizer}, or of {@code DataFetchingEnvironment.getGraphQlContext()} in a resolver.
     *
     * @param context the context of an execution
     * @return the execution, or empty when the context is not one of the library's invocation
     */
    static Optional<GraphQLExecutionRequest> of(GraphQLContext context) {
        return Optional.ofNullable(ExecutionState.of(context));
    }

    /**
     * @return the HTTP request, or the upgrade request of a WebSocket connection; {@code null} for a direct call
     */
    @Nullable HttpRequest<?> getHttpRequest();

    /**
     * @return the HTTP response, which a contributor may change (for example to add a header); empty when the transport
     * has none, as on a WebSocket connection
     */
    Optional<MutableHttpResponse<?>> getHttpResponse();

    /**
     * @return how the operation arrived
     */
    GraphQLTransport getTransport();

    /**
     * @return the attributes of the WebSocket connection; empty on every other transport
     */
    ConvertibleValues<Object> getConnectionAttributes();

    /**
     * @return the input of the execution, as the {@code GraphQLExecutionInputCustomizer} left it; for a
     * {@link GraphQLExecutionInputContributor}, as the contributors before it left it
     */
    ExecutionInput getExecutionInput();

    /**
     * Adds an element to the propagated context of the rest of the execution, for example the signed-in user that a
     * {@link GraphQLContextContributor} has resolved: the resolvers, batch loaders and subscription of the execution run
     * with it. The current thread is not changed: propagate the returned context to run code of your own with it.
     *
     * @param element the element to add
     * @return the propagated context of the execution, with the element in it
     * @throws UnsupportedOperationException when the implementation is not the library's and does not support it
     */
    default PropagatedContext addToPropagatedContext(PropagatedContextElement element) {
        throw new UnsupportedOperationException("This GraphQLExecutionRequest has no propagated context");
    }

}
