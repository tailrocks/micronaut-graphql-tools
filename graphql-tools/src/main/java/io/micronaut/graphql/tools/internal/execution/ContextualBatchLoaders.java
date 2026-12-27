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
import graphql.execution.AbortExecutionException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.graphql.tools.internal.execution.shared.SharedLoaderStore;
import io.micronaut.graphql.tools.internal.observer.BatchObserver;
import org.dataloader.BatchLoader;
import org.dataloader.BatchLoaderEnvironment;
import org.dataloader.BatchLoaderWithContext;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderFactory;
import org.dataloader.DataLoaderOptions;
import org.dataloader.MappedBatchLoader;
import org.dataloader.MappedBatchLoaderWithContext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/**
 * Creates the {@code DataLoader} of a batch loader bean, with the batch function wrapped once so that it runs inside the
 * propagated context of the execution and, for a batch function that receives the {@code BatchLoaderEnvironment}, with the
 * {@code GraphQLContext} of the execution as its context. The wrapper installs the context only when the calling thread does not hold it
 * already (an identity check), so a call on the right thread allocates nothing. A loader with an executor runs that call as a
 * task of the executor, and a loader without one calls inline and allocates nothing for it.
 */
@Internal
final class ContextualBatchLoaders {

    private ContextualBatchLoaders() {
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static DataLoader<?, ?> create(DataLoaderTable.Kind kind, Object bean, ExecutionState state, @Nullable DataLoaderOptions options,
                                   @Nullable BatchCounters.Counter counter, @Nullable BatchObserver.Handle timing,
                                   @Nullable Executor executor, @Nullable SharedLoaderStore<Object, Object> shared, boolean inSubscriptions, @Nullable Object partition) {
        return switch (kind) {
            case BATCH -> DataLoaderFactory.newDataLoader(
                    list(new Batch((BatchLoader) bean, state, counter, timing, executor, shared == null), state, shared, inSubscriptions, partition), options);
            case BATCH_WITH_CONTEXT -> DataLoaderFactory.newDataLoader(
                    list(new BatchWithContext((BatchLoaderWithContext) bean, state, counter, timing, executor, shared == null), state, shared, inSubscriptions, partition), options);
            case MAPPED -> DataLoaderFactory.newMappedDataLoader(
                    mapped(new Mapped((MappedBatchLoader) bean, state, counter, timing, executor, shared == null), state, shared, inSubscriptions, partition), options);
            case MAPPED_WITH_CONTEXT -> DataLoaderFactory.newMappedDataLoader(
                    mapped(new MappedWithContext((MappedBatchLoaderWithContext) bean, state, counter, timing, executor, shared == null), state, shared, inSubscriptions, partition), options);
        };
    }

    private static BatchLoaderWithContext<Object, Object> list(BatchLoaderWithContext<Object, Object> inner, ExecutionState state,
                                                               @Nullable SharedLoaderStore<Object, Object> shared, boolean inSubscriptions, @Nullable Object partition) {
        return shared == null ? inner : new SharedList(inner, shared, state, inSubscriptions, partition);
    }

    private static MappedBatchLoaderWithContext<Object, Object> mapped(MappedBatchLoaderWithContext<Object, Object> inner, ExecutionState state,
                                                                       @Nullable SharedLoaderStore<Object, Object> shared, boolean inSubscriptions, @Nullable Object partition) {
        return shared == null ? inner : new SharedMapped(inner, shared, state, inSubscriptions, partition);
    }

    /** The environment for the keys that one call loads itself: the key contexts of the other keys are not passed on. */
    private static BatchLoaderEnvironment ownedEnvironment(BatchLoaderEnvironment environment, List<Object> keys, List<Object> owned) {
        if (owned.equals(keys)) {
            return environment;
        }
        Map<Object, Object> contexts = environment.getKeyContexts();
        List<Object> ownedContexts = new ArrayList<>(owned.size());
        for (Object key : owned) {
            ownedContexts.add(contexts.get(key));
        }
        return BatchLoaderEnvironment.newBatchLoaderEnvironment().context(environment.getContext()).keyContexts(owned, ownedContexts).build();
    }

    /**
     * Completes the result of a shared batch call in the propagated context of this execution, not in the one of the thread that
     * completed the load, which may be another execution's: the continuations of the result run inside this call.
     */
    private static <T> void completeIn(PropagatedContext context, CompletableFuture<T> out, @Nullable T value, @Nullable Throwable failure) {
        if (installed(context)) {
            complete(out, value, failure);
            return;
        }
        try (PropagatedContext.Scope ignored = context.propagate()) {
            complete(out, value, failure);
        }
    }

    /**
     * Completes the result of a shared batch call in place, so that code that waits for the load needs no thread of an
     * executor. When the result arrives on another thread than the one that made the call, that thread completes every call
     * that joined its load, one after another, so the fields that continue are told to go on on the executor of their
     * execution (see {@link AsyncBoundaryDataFetcher#continueOnExecutor}).
     */
    private static <T> void completeFor(Thread caller, PropagatedContext context, CompletableFuture<T> out,
                                        @Nullable T value, @Nullable Throwable failure) {
        if (Thread.currentThread() == caller) {
            completeIn(context, out, value, failure);
        } else {
            AsyncBoundaryDataFetcher.continueOnExecutor(() -> completeIn(context, out, value, failure));
        }
    }

    private static <T> void complete(CompletableFuture<T> out, @Nullable T value, @Nullable Throwable failure) {
        if (failure != null) {
            out.completeExceptionally(failure);
        } else {
            out.complete(value);
        }
    }

    private static Object wrap(@Nullable Object partition, Object key) {
        return partition == null ? key : new PartitionKey(partition, key);
    }

    /**
     * The loader key of a key of a shared cache.
     *
     * @param stored the key as the cache holds it
     * @return the loader key, without the partition
     */
    static Object unwrapKey(Object stored) {
        return unwrap(stored);
    }

    private static Object unwrap(Object key) {
        return key instanceof PartitionKey partitioned ? partitioned.key() : key;
    }

    private static List<Object> wrapAll(@Nullable Object partition, Collection<Object> keys) {
        List<Object> wrapped = new ArrayList<>(keys.size());
        for (Object key : keys) {
            wrapped.add(wrap(partition, key));
        }
        return wrapped;
    }

    private static List<Object> unwrapAll(List<Object> keys) {
        List<Object> unwrapped = new ArrayList<>(keys.size());
        for (Object key : keys) {
            unwrapped.add(unwrap(key));
        }
        return unwrapped;
    }

    private static boolean installed(PropagatedContext context) {
        return PropagatedContext.getOrEmpty() == context;
    }

    private static BatchLoaderEnvironment withContext(BatchLoaderEnvironment environment, List<Object> keys, List<Object> keyContexts,
                                                      ExecutionState state) {
        if (environment.getContext() != null) {
            return environment;
        }
        ExecutionInput input = state.getExecutionInput();
        if (input == null) {
            return environment;
        }
        return BatchLoaderEnvironment.newBatchLoaderEnvironment().context(input.getGraphQLContext()).keyContexts(keys, keyContexts).build();
    }

    private static BatchLoaderEnvironment withContext(BatchLoaderEnvironment environment, ExecutionState state) {
        if (environment.getContext() != null || state.getExecutionInput() == null) {
            return environment;
        }
        Map<Object, Object> keyContexts = environment.getKeyContexts();
        return withContext(environment, new ArrayList<>(keyContexts.keySet()), new ArrayList<>(keyContexts.values()), state);
    }

    /**
     * Runs the batch function on the executor of its loader. The returned stage follows the stage of the batch function, so a
     * batch function that answers with a pending stage holds no thread of the executor. A rejected task and a failed call fail
     * the stage, and a task that finds its execution cancelled is skipped unless the loader is shared: the batch of a shared loader
     * also answers the executions that joined it, so it always runs.
     */
    private static <T> CompletionStage<T> hop(Executor executor, ExecutionState state, boolean skipCancelled, Supplier<CompletionStage<T>> call) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            executor.execute(() -> run(state, skipCancelled, call, result));
        } catch (RejectedExecutionException e) {
            result.completeExceptionally(e);
        }
        return result;
    }

    private static <T> void run(ExecutionState state, boolean skipCancelled, Supplier<CompletionStage<T>> call, CompletableFuture<T> result) {
        if (result.isDone()) {
            return;
        }
        if (skipCancelled && state.isCancelled()) {
            result.completeExceptionally(new AbortExecutionException("The execution was cancelled"));
            return;
        }
        try {
            CompletionStage<T> stage = call.get();
            stage.whenComplete((value, failure) -> {
                if (failure != null) {
                    result.completeExceptionally(AsyncBoundaryDataFetcher.unwrap(failure));
                } else {
                    result.complete(value);
                }
            });
        } catch (Throwable e) {
            result.completeExceptionally(e);
        }
    }

    private record Batch(BatchLoader<Object, Object> delegate, ExecutionState state, @Nullable BatchCounters.Counter counter,
                         @Nullable BatchObserver.Handle timing, @Nullable Executor executor,
                         boolean skipCancelled)
            implements BatchLoaderWithContext<Object, Object> {

        @Override
        public CompletionStage<List<Object>> load(List<Object> keys, BatchLoaderEnvironment environment) {
            if (counter != null) {
                counter.record(keys.size());
            }
            return executor == null ? call(keys) : hop(executor, state, skipCancelled, () -> call(keys));
        }

        private CompletionStage<List<Object>> call(List<Object> keys) {
            PropagatedContext context = state.propagatedContext();
            if (installed(context)) {
                return timing == null ? delegate.load(keys) : timing.observe(() -> delegate.load(keys));
            }
            try (PropagatedContext.Scope ignored = context.propagate()) {
                return timing == null ? delegate.load(keys) : timing.observe(() -> delegate.load(keys));
            }
        }
    }

    private record BatchWithContext(BatchLoaderWithContext<Object, Object> delegate, ExecutionState state, @Nullable BatchCounters.Counter counter,
                         @Nullable BatchObserver.Handle timing, @Nullable Executor executor,
                         boolean skipCancelled)
            implements BatchLoaderWithContext<Object, Object> {

        @Override
        public CompletionStage<List<Object>> load(List<Object> keys, BatchLoaderEnvironment environment) {
            if (counter != null) {
                counter.record(keys.size());
            }
            BatchLoaderEnvironment seen = withContext(environment, keys, environment.getKeyContextsList(), state);
            return executor == null ? call(keys, seen) : hop(executor, state, skipCancelled, () -> call(keys, seen));
        }

        private CompletionStage<List<Object>> call(List<Object> keys, BatchLoaderEnvironment seen) {
            PropagatedContext context = state.propagatedContext();
            if (installed(context)) {
                return timing == null ? delegate.load(keys, seen) : timing.observe(() -> delegate.load(keys, seen));
            }
            try (PropagatedContext.Scope ignored = context.propagate()) {
                return timing == null ? delegate.load(keys, seen) : timing.observe(() -> delegate.load(keys, seen));
            }
        }
    }

    private record Mapped(MappedBatchLoader<Object, Object> delegate, ExecutionState state, @Nullable BatchCounters.Counter counter,
                         @Nullable BatchObserver.Handle timing, @Nullable Executor executor,
                         boolean skipCancelled)
            implements MappedBatchLoaderWithContext<Object, Object> {

        @Override
        public CompletionStage<Map<Object, Object>> load(Set<Object> keys, BatchLoaderEnvironment environment) {
            if (counter != null) {
                counter.record(keys.size());
            }
            return executor == null ? call(keys) : hop(executor, state, skipCancelled, () -> call(keys));
        }

        private CompletionStage<Map<Object, Object>> call(Set<Object> keys) {
            PropagatedContext context = state.propagatedContext();
            if (installed(context)) {
                return timing == null ? delegate.load(keys) : timing.observe(() -> delegate.load(keys));
            }
            try (PropagatedContext.Scope ignored = context.propagate()) {
                return timing == null ? delegate.load(keys) : timing.observe(() -> delegate.load(keys));
            }
        }
    }

    private record MappedWithContext(MappedBatchLoaderWithContext<Object, Object> delegate, ExecutionState state, @Nullable BatchCounters.Counter counter,
                         @Nullable BatchObserver.Handle timing, @Nullable Executor executor,
                         boolean skipCancelled)
            implements MappedBatchLoaderWithContext<Object, Object> {

        @Override
        public CompletionStage<Map<Object, Object>> load(Set<Object> keys, BatchLoaderEnvironment environment) {
            if (counter != null) {
                counter.record(keys.size());
            }
            BatchLoaderEnvironment seen = withContext(environment, state);
            return executor == null ? call(keys, seen) : hop(executor, state, skipCancelled, () -> call(keys, seen));
        }

        private CompletionStage<Map<Object, Object>> call(Set<Object> keys, BatchLoaderEnvironment seen) {
            PropagatedContext context = state.propagatedContext();
            if (installed(context)) {
                return timing == null ? delegate.load(keys, seen) : timing.observe(() -> delegate.load(keys, seen));
            }
            try (PropagatedContext.Scope ignored = context.propagate()) {
                return timing == null ? delegate.load(keys, seen) : timing.observe(() -> delegate.load(keys, seen));
            }
        }
    }

    /**
     * The key of a value in the cache of a partitioned loader: the partition and the loader key, as one value, so that no two
     * partitions meet. A loader with the global scope uses the loader key itself.
     *
     * @param partition the partition of the execution
     * @param key       the key of the loader
     */
    private record PartitionKey(Object partition, Object key) {
    }

    private record SharedList(BatchLoaderWithContext<Object, Object> inner, SharedLoaderStore<Object, Object> store, ExecutionState state,
                              boolean inSubscriptions, @Nullable Object partition) implements BatchLoaderWithContext<Object, Object> {

        @Override
        public CompletionStage<List<Object>> load(List<Object> keys, BatchLoaderEnvironment environment) {
            // a loader that was created before the operation was known to be a subscription
            if (!inSubscriptions && state.isSubscription()) {
                return inner.load(keys, environment);
            }
            PropagatedContext context = state.propagatedContext();
            CompletableFuture<List<Object>> out = new CompletableFuture<>();
            CompletionStage<Map<Object, Object>> resolved;
            Thread caller = Thread.currentThread();
            try {
                resolved = store.resolve(wrapAll(partition, keys), ownedKeys -> {
                    List<Object> owned = unwrapAll(ownedKeys);
                    return inner.load(owned, ownedEnvironment(environment, keys, owned)).thenApply(values -> {
                        if (values == null || values.size() != owned.size()) {
                            throw new IllegalStateException("The shared batch loader '" + store.name() + "' returned "
                                    + (values == null ? "null" : values.size() + " values") + " for " + owned.size() + " keys");
                        }
                        Map<Object, Object> byKey = new HashMap<>();
                        for (int i = 0; i < owned.size(); i++) {
                            byKey.put(ownedKeys.get(i), values.get(i));
                        }
                        return byKey;
                    });
                });
            } catch (RuntimeException e) {
                out.completeExceptionally(e);
                return out;
            }
            resolved.whenComplete((map, failure) -> {
                List<Object> values = null;
                if (failure == null) {
                    values = new ArrayList<>(keys.size());
                    for (Object key : keys) {
                        values.add(map.get(wrap(partition, key)));
                    }
                }
                completeFor(caller, context, out, values, failure);
            });
            return out;
        }
    }

    private record SharedMapped(MappedBatchLoaderWithContext<Object, Object> inner, SharedLoaderStore<Object, Object> store, ExecutionState state,
                                boolean inSubscriptions, @Nullable Object partition) implements MappedBatchLoaderWithContext<Object, Object> {

        @Override
        public CompletionStage<Map<Object, Object>> load(Set<Object> keys, BatchLoaderEnvironment environment) {
            // a loader that was created before the operation was known to be a subscription
            if (!inSubscriptions && state.isSubscription()) {
                return inner.load(keys, environment);
            }
            PropagatedContext context = state.propagatedContext();
            CompletableFuture<Map<Object, Object>> out = new CompletableFuture<>();
            List<Object> keyList = new ArrayList<>(keys);
            CompletionStage<Map<Object, Object>> resolved;
            Thread caller = Thread.currentThread();
            try {
                resolved = store.resolve(wrapAll(partition, keyList), ownedKeys -> {
                    List<Object> owned = unwrapAll(ownedKeys);
                    return inner.load(new LinkedHashSet<>(owned), ownedEnvironment(environment, keyList, owned)).thenApply(loaded -> {
                        if (partition == null || loaded == null) {
                            return loaded;
                        }
                        Map<Object, Object> byKey = new HashMap<>();
                        // asked key by key, so that the lookup rules of the map of the batch function hold, as without a partition
                        for (Object key : owned) {
                            byKey.put(wrap(partition, key), loaded.get(key));
                        }
                        return byKey;
                    });
                });
            } catch (RuntimeException e) {
                out.completeExceptionally(e);
                return out;
            }
            resolved.whenComplete((map, failure) -> {
                Map<Object, Object> values = null;
                if (failure == null) {
                    values = new HashMap<>();
                    for (Object key : keyList) {
                        values.put(key, map.get(wrap(partition, key)));
                    }
                }
                completeFor(caller, context, out, values, failure);
            });
            return out;
        }
    }

}
