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
package io.micronaut.graphql.tools.internal.ws;

import graphql.ExecutionResult;
import graphql.execution.AbortExecutionException;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.OperationDefinition;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import jakarta.inject.Singleton;
import org.jspecify.annotations.Nullable;

/** {@code graphql-ws.subscriptions-only}: refuses a query or a mutation of a WebSocket before a resolver runs. */
@Internal
@Singleton
@Requires(bean = GraphQLToolsConfiguration.WsConfiguration.class, beanProperty = "subscriptionsOnly", value = "true")
final class SubscriptionsOnly extends SimplePerformantInstrumentation {

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                         @Nullable InstrumentationState state) {
        ExecutionContext execution = parameters.getExecutionContext();
        ExecutionState request = ExecutionState.of(execution.getGraphQLContext());
        if (request != null && request.getTransport() == GraphQLTransport.WEBSOCKET
                && execution.getOperationDefinition().getOperation() != OperationDefinition.Operation.SUBSCRIPTION) {
            throw new AbortExecutionException("Only subscriptions are served over WebSocket.");
        }
        return SimpleInstrumentationContext.noOp();
    }
}
