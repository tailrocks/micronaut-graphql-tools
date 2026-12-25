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

import graphql.ExecutionInput;
import graphql.GraphQLContext;
import graphql.execution.AbortExecutionException;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.propagation.PropagatedContext;
import org.dataloader.DataLoaderRegistry;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs the method of a field on the executor that its {@code @ExecuteOn} names. The planner places it only where that
 * executor differs from the executor of the operation, so a field that already runs there pays nothing. It returns a
 * future that completes on the field's executor: the children of the field that are synchronous continue on that
 * executor, which is why it must be sized for the field and its children. When the method returns a stage, the future
 * follows it. The captured propagated context is installed in the task when the thread does not hold it already.
 *
 * <p>graphql-java dispatches the loaders of a level when it has fetched the fields of the level, and a field that hops
 * counts as fetched before its method has run, so a load of the method can come too late for that dispatch. The fetcher
 * counts the hops of the execution that are on their way and dispatches the registry when the last one has run. A load
 * that the method queues before it returns is queued before its own hop is counted down.</p>
 */
@Internal
public final class ExecutorHopDataFetcher implements DataFetcher<Object> {

    /** The registry of an execution input that was given none. */
    private static final DataLoaderRegistry NO_LOADERS =
            ExecutionInput.newExecutionInput().query("{ __typename }").build().getDataLoaderRegistry();
    /**
     * The key of the count of hops that are on their way, in the GraphQL context of an execution: an execution in which no
     * field hops has no such entry.
     */
    private static final Object PENDING_HOPS = new Object();

    private final Executor executor;
    private final DataFetcher<Object> delegate;

    /**
     * @param executor the executor of the field
     * @param delegate the fetcher that invokes the method, or an adapter around it
     */
    public ExecutorHopDataFetcher(Executor executor, DataFetcher<Object> delegate) {
        this.executor = executor;
        this.delegate = delegate;
    }

    @Override
    public Object get(DataFetchingEnvironment environment) {
        ExecutionState state = ExecutionState.of(environment.getGraphQlContext());
        PropagatedContext captured = state == null ? PropagatedContext.getOrEmpty()
                : PropagatedContext.exists() ? ExecutionState.withRequest(PropagatedContext.getOrEmpty(), state.getTransport(), state.getHttpRequest())
                : state.propagatedContext();
        CompletableFuture<Object> result = new HopFuture();
        Hops hops = hops(environment.getGraphQlContext(), environment.getDataLoaderRegistry());
        hops.pending.incrementAndGet();
        boolean submitted = false;
        try {
            executor.execute(() -> run(environment, captured, result, state, hops));
            submitted = true;
        } catch (RejectedExecutionException e) {
            result.completeExceptionally(e);
        } finally {
            if (!submitted) {
                hopEnded(environment, hops);
            }
        }
        if (state != null && !result.isDone()) {
            // a method with a plain return type has no async boundary, and the operation waits for it all the same
            state.awaitingResult();
        }
        return result;
    }

    private void run(DataFetchingEnvironment environment, PropagatedContext captured, CompletableFuture<Object> result,
                     @Nullable ExecutionState state, Hops hops) {
        if (result.isDone()) {
            hopEnded(environment, hops);
            return;
        }
        if (state != null && state.isCancelled()) {
            result.completeExceptionally(new AbortExecutionException("The execution was cancelled"));
            hopEnded(environment, hops);
            return;
        }
        if (PropagatedContext.getOrEmpty() == captured) {
            invokeAndEndHop(environment, result, hops);
            return;
        }
        try (PropagatedContext.Scope ignored = captured.propagate()) {
            invokeAndEndHop(environment, result, hops);
        }
    }

    private void invokeAndEndHop(DataFetchingEnvironment environment, CompletableFuture<Object> result, Hops hops) {
        LazyDataLoaderRegistry lazy = hops.registry instanceof LazyDataLoaderRegistry own ? own : null;
        if (lazy != null) {
            lazy.watchLookups();
        }
        Object value = null;
        Throwable failure = null;
        try {
            value = delegate.get(environment);
        } catch (Throwable e) {
            failure = e;
        }
        // of a registry of the application the library does not see the lookups, so it takes it that the method loaded
        if (lazy == null || lazy.lookedUp()) {
            hops.loaded = true;
        }
        try {
            hopEnded(environment, hops);
        } finally {
            // the synchronous children of the field run inside this call, so the hop is counted down before it
            if (failure != null) {
                result.completeExceptionally(failure);
            } else {
                follow(value, result);
            }
        }
    }

    /**
     * The method of a field that hopped has returned, or it will not run at all. After the last one the loads are dispatched,
     * when one of them looked a loader up: without that, the queued loads are of other fields, and graphql-java dispatches them.
     */
    private static void hopEnded(DataFetchingEnvironment environment, Hops hops) {
        if (hops.pending.decrementAndGet() != 0 || !hops.loaded) {
            return;
        }
        // cleared before the dispatch: a hop that reads false here had loaded before this write, so the dispatch takes its load
        hops.loaded = false;
        DataLoaderRegistry registry = environment.getDataLoaderRegistry();
        if (registry instanceof LazyDataLoaderRegistry lazy ? lazy.hasLoaders() : registry != null && registry != NO_LOADERS) {
            registry.dispatchAll();
        }
    }

    /** The hops of the execution. An execution that runs with a copy of the context of another one has a registry of its own. */
    private static Hops hops(GraphQLContext context, DataLoaderRegistry registry) {
        synchronized (context) {
            Hops hops = context.get(PENDING_HOPS);
            if (hops == null || hops.registry != registry) {
                hops = new Hops(registry);
                context.put(PENDING_HOPS, hops);
            }
            return hops;
        }
    }

    private void follow(@Nullable Object value, CompletableFuture<Object> result) {
        try {
            if (value instanceof CompletionStage<?> stage) {
                Thread hopThread = Thread.currentThread();
                stage.whenComplete((v, failure) -> {
                    if (Thread.currentThread() == hopThread) {
                        finish(result, v, failure);
                        return;
                    }
                    // the stage completed elsewhere: the field completes on its executor, so its children continue there
                    try {
                        executor.execute(() -> finish(result, v, failure));
                    } catch (RejectedExecutionException e) {
                        result.completeExceptionally(e);
                    }
                });
                if (stage instanceof AsyncBoundaryDataFetcher.LibraryFuture && stage instanceof CompletableFuture<?> source) {
                    result.whenComplete((v, failure) -> {
                        if (result.isCancelled()) {
                            source.cancel(true);
                        }
                    });
                }
            } else {
                result.complete(value);
            }
        } catch (Throwable e) {
            result.completeExceptionally(e);
        }
    }

    private static void finish(CompletableFuture<Object> result, Object value, Throwable failure) {
        if (failure != null) {
            result.completeExceptionally(AsyncBoundaryDataFetcher.unwrap(failure));
        } else {
            result.complete(value);
        }
    }

    /** The future of the hop. */
    private static final class HopFuture extends CompletableFuture<Object> implements AsyncBoundaryDataFetcher.LibraryFuture {
    }

    /** The hops of one execution that are on their way. */
    private static final class Hops {

        private final AtomicInteger pending = new AtomicInteger();
        private final DataLoaderRegistry registry;
        // whether a method that hopped looked a loader up since the last dispatch; written before its own count down
        private volatile boolean loaded;

        private Hops(DataLoaderRegistry registry) {
            this.registry = registry;
        }
    }
}
