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
package io.micronaut.graphql.tools.internal.execution;

import graphql.execution.AbortExecutionException;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.propagation.PropagatedContext;
import reactor.core.scheduler.NonBlocking;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;

/**
 * The continuation guard of a field that returns its value later. graphql-java resolves the children of such a field on
 * whichever thread completes the future, which can be an event-loop thread of the HTTP client, and without the
 * request's propagated context. The fetcher returns a new future that the library completes: inside the context that
 * the execution captured and, when the source completed on a Netty event-loop thread (a
 * {@link NonBlocking} thread, which Micronaut's event-loop threads are while
 * {@code micronaut.netty.default-thread-factory-reactor-non-blocking} is {@code true}, its default), on the executor
 * that runs the request. An exception is unwrapped from {@link CompletionException} and {@link ExecutionException}
 * first, so that the error handling sees its real type.
 *
 * <p>A future that is already done, without a failure, on a thread that holds the context is returned as it is: it
 * allocates nothing, unless the execution is cancelled: then the boundary aborts it. Otherwise a call allocates one object, which is both the returned future and the callback of the
 * source. A result that is not a stage (null, or a {@code DataFetcherResult} of an argument that did not convert) and an
 * execution that the library's invocation did not start pass through.</p>
 */
@Internal
public final class AsyncBoundaryDataFetcher implements DataFetcher<Object> {

    /** Set while a thread completes the calls that joined a shared load: it must not run the fields of one of them. */
    private static final ThreadLocal<Boolean> COMPLETES_OTHERS = new ThreadLocal<>();

    private final DataFetcher<Object> delegate;

    /**
     * @param delegate the fetcher that returns the stage: the method fetcher, or an adapter around it
     */
    public AsyncBoundaryDataFetcher(DataFetcher<Object> delegate) {
        this.delegate = delegate;
    }

    @Override
    public Object get(DataFetchingEnvironment environment) throws Exception {
        Object result = delegate.get(environment);
        if (!(result instanceof CompletionStage<?> stage)) {
            return result;
        }
        ExecutionState state = ExecutionState.of(environment.getGraphQlContext());
        if (state == null) {
            return result;
        }
        if (result instanceof CompletableFuture<?> future && doneWithoutFailure(future)
                && !state.isCancelled() && PropagatedContext.getOrEmpty() == state.propagatedContext()) {
            return result;
        }
        Boundary boundary = new Boundary(state, stage);
        boolean registered = state.register(boundary);
        if (registered) {
            state.awaitingResult();
        }
        stage.whenComplete(boundary);
        if (!registered) {
            boundary.abort();
        }
        return boundary;
    }

    /**
     * Runs a completion after which every async field that continues does so on the executor of its execution.
     *
     * @param completion completes calls of executions other than the one of the current thread
     */
    static void continueOnExecutor(Runnable completion) {
        Boolean outer = COMPLETES_OTHERS.get();
        COMPLETES_OTHERS.set(Boolean.TRUE);
        try {
            completion.run();
        } finally {
            if (outer == null) {
                COMPLETES_OTHERS.remove();
            }
        }
    }

    // CompletableFuture.completedStage, failedStage and minimalCompletionStage return a CompletableFuture that refuses to be
    // inspected: such a stage is not done as far as the fast path knows, and the boundary completes from its callback
    private static boolean doneWithoutFailure(CompletableFuture<?> future) {
        try {
            return future.isDone() && !future.isCompletedExceptionally();
        } catch (UnsupportedOperationException e) {
            return false;
        }
    }

    /**
     * @param failure what a stage completed with
     * @return the failure without the {@link CompletionException} and {@link ExecutionException} layers around it
     */
    public static Throwable unwrap(Throwable failure) {
        Throwable result = failure;
        while ((result instanceof CompletionException || result instanceof ExecutionException) && result.getCause() != null) {
            result = result.getCause();
        }
        return result;
    }

    /** The future that graphql-java continues on, and the callback of the source. */
    private static final class Boundary extends ExecutionState.PendingStage implements BiConsumer<Object, Throwable> {

        // cleared once the cancelled stage is done: a future of the application, which the library leaves pending, keeps
        // this object as its callback, and must not keep the request with it
        @Nullable
        private ExecutionState state;
        private final CompletionStage<?> source;

        Boundary(ExecutionState state, CompletionStage<?> source) {
            this.state = state;
            this.source = source;
        }

        /** Cancelling the returned future (graphql-java does on a timeout) cancels the source when the library made it. */
        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (cancelled) {
                ExecutionState execution = state;
                if (execution != null) {
                    execution.unregister(this);
                    state = null;
                }
                cancelSource(mayInterruptIfRunning);
            }
            return cancelled;
        }

        private boolean cancelSource(boolean mayInterruptIfRunning) {
            return source instanceof LibraryFuture && source instanceof CompletableFuture<?> future
                    && future.cancel(mayInterruptIfRunning);
        }

        /** The callback of a source that this cancelled completes the stage; a source that this leaves alone gets the abort here. */
        @Override
        void abort() {
            if (!cancelSource(true)) {
                accept(null, null);
            }
        }

        @Override
        public void accept(Object value, Throwable failure) {
            ExecutionState execution = state;
            if (execution == null) {
                // the late result of a source that was left alone: the field has ended
                return;
            }
            Executor executor = execution.requestExecutor();
            boolean nonBlocking = Thread.currentThread() instanceof NonBlocking;
            if (executor != null && (nonBlocking || COMPLETES_OTHERS.get() != null)) {
                try {
                    executor.execute(() -> completeInContext(execution, value, failure));
                } catch (RejectedExecutionException e) {
                    completeInContext(execution, nonBlocking ? null : value, nonBlocking ? e : failure);
                }
            } else {
                completeInContext(execution, value, failure);
            }
        }

        private void completeInContext(ExecutionState execution, Object value, Throwable failure) {
            PropagatedContext captured = execution.propagatedContext();
            if (PropagatedContext.getOrEmpty() == captured) {
                finish(execution, value, failure);
                return;
            }
            try (PropagatedContext.Scope ignored = captured.propagate()) {
                finish(execution, value, failure);
            }
        }

        private void finish(ExecutionState execution, Object value, Throwable failure) {
            execution.unregister(this);
            if (execution.isCancelled()) {
                state = null;
                completeExceptionally(new AbortExecutionException("The execution was cancelled"));
            } else if (failure != null) {
                completeExceptionally(unwrap(failure));
            } else {
                complete(value);
            }
        }
    }

    /**
     * Marks a {@link CompletableFuture} that the library made for one field of one execution, so that its {@code cancel}
     * stops only the work of that field: the subscription of an adapted publisher, the coroutine of a {@code suspend}
     * resolver, the task of an executor hop. A cancelled execution cancels these and no other future: one that a resolver
     * returned belongs to the application, which can hand the same one to other executions.
     */
    public interface LibraryFuture {
    }
}
