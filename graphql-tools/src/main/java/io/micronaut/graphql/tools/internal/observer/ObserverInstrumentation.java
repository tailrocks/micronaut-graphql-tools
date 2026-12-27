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
package io.micronaut.graphql.tools.internal.observer;

import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQLContext;
import graphql.execution.instrumentation.InstrumentationContext;
import io.micronaut.context.annotation.Requires;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationCreateStateParameters;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.execution.instrumentation.parameters.InstrumentationExecutionParameters;
import graphql.language.OperationDefinition;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.execution.GraphQLRequestObserver;
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutClaim;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * The one {@code Instrumentation} bean that the library adds for observers. It exists only when there is a
 * {@link GraphQLRequestObserver} bean: the metrics and the tracing modules contribute one each, and an application may add its
 * own. It implements the request-level hooks and nothing at field level, so an execution with it installed pays nothing per
 * field: graphql-java gets the no-op field hooks of {@link SimplePerformantInstrumentation}. However many observers are on, the
 * library adds one instrumentation to the chain. An observer that throws is logged at warn level and skipped for that call: it
 * never fails the request, and the other observers still get every call of theirs. The stack trace of an observer that fails
 * on every request is logged once for each observer class and step; the later failures log one line. The calls that follow a failed
 * {@code start} are skipped for that observer, which has no token. A request that graphql-java never gets reaches the observers
 * through {@link #observeUnreached}.
 */
@Internal
@Singleton
@Requires(beans = GraphQLRequestObserver.class)
public final class ObserverInstrumentation extends SimplePerformantInstrumentation {

    private static final Logger LOG = LoggerFactory.getLogger(ObserverInstrumentation.class);

    /** The token of an observer whose {@code start} threw: the later calls of the request skip it. */
    private static final Object FAILED = new Object();

    private final GraphQLRequestObserver[] observers;
    private final FailureLog failures = new FailureLog(LOG);

    ObserverInstrumentation(List<GraphQLRequestObserver> observers) {
        this.observers = observers.toArray(new GraphQLRequestObserver[0]);
    }

    @Override
    public InstrumentationState createState(InstrumentationCreateStateParameters parameters) {
        return new RequestState(observers.length);
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecution(InstrumentationExecutionParameters parameters,
                                                                  InstrumentationState state) {
        RequestState request = (RequestState) state;
        ExecutionInput input = parameters.getExecutionInput();
        TimeoutClaim claim = parameters.getGraphQLContext().get(TimeoutClaim.class);
        if (claim != null) {
            // the claim is of this execution only: a resolver can run another one with a copy of the context
            parameters.getGraphQLContext().delete(TimeoutClaim.class);
            request.claim = claim;
            if (!claim.starts()) {
                // the timeout answers the request, and ends it as one that was never reached
                return SimpleInstrumentationContext.noOp();
            }
        }
        for (int i = 0; i < observers.length; i++) {
            request.tokens[i] = start(observers[i], parameters.getGraphQLContext());
        }
        if (claim != null) {
            claim.observedBy(result -> end(request, input, result, null));
        }
        return SimpleInstrumentationContext.whenCompleted((result, failure) -> {
            TimeoutClaim owner = request.claim;
            if (owner == null || owner.reportsExecution()) {
                end(request, input, result, failure);
            } else if (request.dispatching == Thread.currentThread()) {
                // the timeout has ended the observers on another thread, and an Error left graphql-java without the dispatch
                dispatched(request);
            }
        });
    }

    private void end(RequestState request, ExecutionInput input, ExecutionResult result, Throwable failure) {
        String name = request.operationName != null ? request.operationName : input.getOperationName();
        for (int i = 0; i < observers.length; i++) {
            end(observers[i], request.tokens[i], name, request.operationType, result, failure, input.getGraphQLContext());
        }
    }

    private void dispatched(RequestState request) {
        request.dispatching = null;
        for (int i = observers.length - 1; i >= 0; i--) {
            dispatched(observers[i], request.tokens[i]);
        }
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                         InstrumentationState state) {
        OperationDefinition operation = parameters.getExecutionContext().getOperationDefinition();
        RequestState request = (RequestState) state;
        request.operationName = operation.getName();
        request.operationType = operation.getOperation().name().toLowerCase(Locale.ROOT);
        GraphQLContext context = parameters.getExecutionContext().getGraphQLContext();
        TimeoutClaim claim = request.claim;
        if (claim != null && claim.isTimedOut()) {
            return SimpleInstrumentationContext.noOp();
        }
        for (int i = 0; i < observers.length; i++) {
            operationStarted(observers[i], request.tokens[i], context, request.operationName, request.operationType);
        }
        request.dispatching = Thread.currentThread();
        return new Dispatch(request);
    }

    /**
     * Observes a request that is answered without graphql-java running it: {@code start} and {@code end} of every observer, in
     * the order of an execution, with no operation type and the same handling of an observer that throws.
     *
     * @param context       the GraphQL context of the request
     * @param operationName the operation name of the request, or null
     * @param result        the answer
     */
    public void observeUnreached(GraphQLContext context, @Nullable String operationName, ExecutionResult result) {
        Object[] tokens = new Object[observers.length];
        for (int i = 0; i < observers.length; i++) {
            tokens[i] = start(observers[i], context);
        }
        for (int i = 0; i < observers.length; i++) {
            end(observers[i], tokens[i], operationName, null, result, null, context);
        }
    }

    private Object start(GraphQLRequestObserver observer, GraphQLContext context) {
        try {
            return observer.start(context);
        } catch (Throwable e) {
            warn(observer, "start", e);
            return FAILED;
        }
    }

    private void operationStarted(GraphQLRequestObserver observer, Object token, GraphQLContext context,
                                         String operationName, String operationType) {
        if (token == FAILED) {
            return;
        }
        try {
            observer.operationStarted(token, context, operationName, operationType);
        } catch (Throwable e) {
            warn(observer, "operationStarted", e);
        }
    }

    private void dispatched(GraphQLRequestObserver observer, Object token) {
        if (token == FAILED) {
            return;
        }
        try {
            observer.dispatched(token);
        } catch (Throwable e) {
            warn(observer, "dispatched", e);
        }
    }

    private void end(GraphQLRequestObserver observer, Object token, String operationName, String operationType,
                            ExecutionResult result, Throwable failure, GraphQLContext context) {
        if (token == FAILED) {
            return;
        }
        try {
            observer.end(token, operationName, operationType, result, failure, context);
        } catch (Throwable e) {
            warn(observer, "end", e);
        }
    }

    private void warn(GraphQLRequestObserver observer, String step, Throwable failure) {
        String name = observer.getClass().getName();
        failures.warn(name + ' ' + step, "The GraphQL request observer " + name + " threw in " + step + "; the request is not affected", failure);
    }

    /**
     * Tells the observers that the operation returned its future. graphql-java 21 calls {@code onDispatched(CompletableFuture)}
     * and 22 and later call {@code onDispatched()}: the class has both, and neither is an override of the version it compiles
     * against.
     */
    private final class Dispatch implements InstrumentationContext<ExecutionResult> {

        private final RequestState request;

        private Dispatch(RequestState request) {
            this.request = request;
        }

        public void onDispatched(CompletableFuture<ExecutionResult> result) {
            onDispatched();
        }

        public void onDispatched() {
            dispatched(request);
        }

        @Override
        public void onCompleted(ExecutionResult result, Throwable failure) {
        }
    }

    private static final class RequestState implements InstrumentationState {

        private final Object[] tokens;
        @Nullable
        private TimeoutClaim claim;
        private volatile String operationName;
        private volatile String operationType;
        /** The thread that runs the synchronous part of the operation, until the observers are told that it is over. */
        @Nullable
        private volatile Thread dispatching;

        private RequestState(int observers) {
            this.tokens = new Object[observers];
        }
    }

}
