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

import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.execution.DataLoaderKey;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner;
import io.micronaut.graphql.tools.internal.execution.shared.SharedLoaderStore;
import io.micronaut.graphql.tools.internal.execution.shared.SharedPartitionException;
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import org.dataloader.BatchLoader;
import org.dataloader.BatchLoaderWithContext;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderOptions;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;
import org.dataloader.MappedBatchLoaderWithContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The {@code DataLoaderRegistry} of one execution. It holds no loader when it is created: a loader is created from the
 * startup table on first use, by name (the {@code DataFetchingEnvironment#getDataLoader} path) or by index (a typed
 * {@code DataLoader} parameter, which does no string lookup), and is then registered in the map of the registry, so that
 * the dispatch and the list of loaders see only loaders that were created. A registered but unused loader costs nothing.
 *
 * <p>The index lookup reads an immutable snapshot of the loaders created so far. A loader is created under a short
 * monitor that holds no I/O and never calls a batch function, so two threads never create two loaders of one name.</p>
 */
@Internal
public final class LazyDataLoaderRegistry extends DataLoaderRegistry implements DataLoaderKey.Lookup {

    private static final Logger LOG = LoggerFactory.getLogger(LazyDataLoaderRegistry.class);
    private static final Created NONE = new Created(new int[0], new DataLoader<?, ?>[0]);
    private final DataLoaderTable table;
    private final ExecutionState state;
    @Nullable
    private final BatchCounters counters;
    private volatile Created created = NONE;
    // the threads that run the method of a field that hopped, and whether each looked a loader up; null until a field hops
    @Nullable
    private volatile Map<Thread, Boolean> hopThreads;
    private final Object partitionLock = new Object();
    @Nullable
    private volatile Object partition;
    @Nullable
    private volatile SharedPartitionException partitionFailure;

    LazyDataLoaderRegistry(DataLoaderTable table, ExecutionState state, @Nullable BatchCounters counters) {
        this.table = table;
        this.state = state;
        this.counters = counters;
    }

    /**
     * The loader of a table entry, created on first use.
     *
     * @param index the index of the loader in the table
     * @return the loader of this execution
     */
    public DataLoader<?, ?> loader(int index) {
        noteLookup();
        Created snapshot = created;
        int[] indexes = snapshot.indexes;
        for (int i = 0; i < indexes.length; i++) {
            if (indexes[i] == index) {
                return snapshot.loaders[i];
            }
        }
        return create(index);
    }

    /**
     * @return whether a loader was created or registered, so that there is something to dispatch
     */
    boolean hasLoaders() {
        return !dataLoaders.isEmpty();
    }

    /** Starts to note whether the current thread, which runs the method of a field that hopped, looks a loader up. */
    void watchLookups() {
        Map<Thread, Boolean> threads = hopThreads;
        if (threads == null) {
            synchronized (this) {
                threads = hopThreads;
                if (threads == null) {
                    threads = new ConcurrentHashMap<>();
                    hopThreads = threads;
                }
            }
        }
        threads.put(Thread.currentThread(), Boolean.FALSE);
    }

    /**
     * @return whether the current thread looked a loader up or registered one since {@link #watchLookups()}
     */
    boolean lookedUp() {
        Map<Thread, Boolean> threads = hopThreads;
        return threads != null && Boolean.TRUE.equals(threads.remove(Thread.currentThread()));
    }

    private void noteLookup() {
        Map<Thread, Boolean> threads = hopThreads;
        if (threads != null) {
            threads.replace(Thread.currentThread(), Boolean.TRUE);
        }
    }

    /**
     * The loader of a table entry as the field of an environment gets it: the loader of {@link #loader(int)}, looked up
     * through the environment. With an opt-in dispatch strategy, graphql-java 25 and later return it in a wrapper that
     * reports each load to the strategy, and a load on the loader itself would never be dispatched.
     *
     * @param index       the index of the loader in the table
     * @param environment the environment of the field
     * @return the loader of this execution
     */
    public DataLoader<?, ?> loader(int index, DataFetchingEnvironment environment) {
        loader(index);
        return environment.getDataLoader(table.entry(index).name());
    }

    @Override
    public <K, V> DataLoader<K, V> getDataLoader(DataLoaderKey<K, V> key, DataFetchingEnvironment environment) {
        getDataLoader(key);
        return environment.getDataLoader(table.entry(key.getBeanClass()).name());
    }

    /**
     * The loader of a name.
     *
     * @param key the name of a loader bean, or of a loader that a contributor registered
     * @param <K> the key type, chosen by the caller
     * @param <V> the value type, chosen by the caller
     * @return the loader, never null
     * @throws IllegalArgumentException when no loader bean and no registered loader has this name; the message names the
     *                                  requested name and the names that exist
     */
    @Override
    public <K, V> DataLoader<K, V> getDataLoader(String key) {
        DataLoader<K, V> found = find(key);
        if (found == null) {
            throw new IllegalArgumentException("No DataLoader is named '" + key + "'. " + table.names(dataLoaders.keySet())
                    + " Fix: use the name of a batch loader bean, as written in its @Named qualifier or its class name, "
                    + "or declare a DataLoader parameter instead of looking the loader up by name.");
        }
        return found;
    }

    /**
     * The loader of a handle: the loader that the lookup by the name of the bean returns.
     *
     * @param key the handle, built from the class of a batch loader bean
     * @param <K> the key type of the handle
     * @param <V> the value type of the handle
     * @return the loader, never null
     * @throws IllegalArgumentException when no batch loader bean has the class of the handle
     */
    @Override
    @SuppressWarnings("unchecked")
    public <K, V> DataLoader<K, V> getDataLoader(DataLoaderKey<K, V> key) {
        DataLoaderTable.Entry entry = table.entry(key.getBeanClass());
        if (entry == null) {
            throw new IllegalArgumentException(table.unknownType(key.getBeanClass()));
        }
        if (!key.equals(handleOf(entry.kind().type(), key.getBeanClass()))) {
            throw new IllegalArgumentException("The DataLoaderKey of " + key.getBeanClass().getName() + " is for "
                    + declaredInterface(key).getSimpleName() + ", but the bean is served as " + entry.kind().type().getSimpleName()
                    + " (" + entry.describe() + "), so the types of the handle do not fit the loader. Fix: use the factory method of "
                    + "the interface that the bean is served as, or look the loader up by its name.");
        }
        return (DataLoader<K, V>) find(entry.name());
    }

    @Override
    public <K, V> DataLoader<K, V> computeIfAbsent(String key, Function<String, DataLoader<?, ?>> mappingFunction) {
        DataLoader<K, V> existing = find(key);
        if (existing != null) {
            return existing;
        }
        // Not inside the map: the map would hold one of its bins while the function runs, and the function and other threads
        // create bean loaders, which writes into the map under the monitor of this registry. The calls of this method run one
        // at a time, on the monitor of the map, which nothing else takes.
        synchronized (dataLoaders) {
            existing = find(key);
            if (existing == null) {
                DataLoader<?, ?> made = mappingFunction.apply(key);
                existing = find(key);
                if (existing == null && made != null) {
                    // one step, so that a loader that another thread registers now is not replaced
                    existing = super.computeIfAbsent(key, name -> made);
                }
            }
            return (DataLoader<K, V>) existing;
        }
    }

    /**
     * Registers a loader of the application under a name.
     *
     * @param key    the name of the loader
     * @param dataLoader the loader
     * @return this registry
     * @throws IllegalArgumentException when a loader bean serves the name; the message names the name and the bean class
     */
    @Override
    public DataLoaderRegistry register(String key, DataLoader<?, ?> dataLoader) {
        rejectBeanName(key);
        noteLookup();
        return super.register(key, dataLoader);
    }

    /**
     * Removes a loader that application code registered under a name. A name that a loader bean serves is rejected, because
     * the bean loader is not a registered loader and the removal would leave the queued loads of a batch unanswered.
     *
     * @param key the name of the loader
     * @return this registry
     * @throws IllegalArgumentException when a loader bean serves the name; the message names the name and the bean class
     */
    @Override
    public DataLoaderRegistry unregister(String key) {
        DataLoaderTable.Entry entry = table.entry(key);
        if (entry != null) {
            throw new IllegalArgumentException("Cannot unregister the name '" + key + "': it is served by the batch loader bean of "
                    + DataLoaderTable.declaredType(entry.definition()).getName() + ", and only a loader that application code "
                    + "registered can be unregistered. Fix: unregister the loader that you registered under another name.");
        }
        return super.unregister(key);
    }

    /**
     * Registers a loader under a name and returns the loader that the registry holds, as java-dataloader 5 and later offer.
     *
     * @param key        the name of the loader
     * @param dataLoader the loader
     * @param <K>        the key type, chosen by the caller
     * @param <V>        the value type, chosen by the caller
     * @return the registered loader
     * @throws IllegalArgumentException when a loader bean serves the name
     */
    public <K, V> DataLoader<K, V> registerAndGet(String key, DataLoader<?, ?> dataLoader) {
        register(key, dataLoader);
        return getDataLoader(key);
    }

    private void rejectBeanName(String key) {
        DataLoaderTable.Entry entry = table.entry(key);
        if (entry != null) {
            throw new IllegalArgumentException("Cannot register a DataLoader under the name '" + key + "': the name is taken by the "
                    + "batch loader bean of " + DataLoaderTable.declaredType(entry.definition()).getName() + ", so the registration "
                    + "would shadow it. Fix: register the loader under a name that no batch loader bean uses, or change the bean instead.");
        }
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private <K, V> DataLoader<K, V> find(String key) {
        noteLookup();
        DataLoader<K, V> registered = super.getDataLoader(key);
        if (registered != null) {
            return registered;
        }
        DataLoaderTable.Entry entry = table.entry(key);
        return entry == null ? null : (DataLoader<K, V>) loader(entry.index());
    }

    private DataLoader<?, ?> create(int index) {
        DataLoaderTable.Entry entry = table.entry(index);
        // the bean is looked up outside the monitor: a first use of a lazy singleton may take a while
        Object bean = table.beanContext().getBean(entry.definition());
        // the partition is named outside the monitor: it calls the application's partitioner
        Object loaderPartition = shared(entry) != null && entry.partitioned() ? partition() : null;
        synchronized (this) {
            Created snapshot = created;
            for (int i = 0; i < snapshot.indexes.length; i++) {
                if (snapshot.indexes[i] == index) {
                    return snapshot.loaders[i];
                }
            }
            DataLoader<?, ?> registered = super.getDataLoader(entry.name());
            DataLoader<?, ?> loader = registered != null ? registered
                    : ContextualBatchLoaders.create(entry.kind(), bean, state, options(entry),
                            counters == null ? null : counters.counter(entry.name()), entry.timing(), entry.executor(), shared(entry), entry.sharedInSubscriptions(), loaderPartition);
            int size = snapshot.indexes.length;
            int[] indexes = Arrays.copyOf(snapshot.indexes, size + 1);
            DataLoader<?, ?>[] loaders = Arrays.copyOf(snapshot.loaders, size + 1);
            indexes[size] = index;
            loaders[size] = loader;
            if (registered == null) {
                dataLoaders.put(entry.name(), loader);
            }
            created = new Created(indexes, loaders);
            return loader;
        }
    }

    /**
     * The partition of this execution, named by the application's partitioner on the first call and kept for the execution,
     * and so is its failure. A partitioner that throws or returns null fails the loader, on the first call and on every later
     * one with the same exception, and is not asked again: the execution never falls back to a cache of another partition or
     * to one that every caller shares, and a flaky partitioner cannot name a partition for one field after it failed another.
     */
    private Object partition() {
        Object known = partition;
        if (known != null) {
            return known;
        }
        synchronized (partitionLock) {
            if (partition == null && partitionFailure == null) {
                name();
            }
            if (partitionFailure != null) {
                throw partitionFailure;
            }
            return partition;
        }
    }

    /** Asks the partitioner, once for the execution, and keeps the partition or the failure. The caller holds the partition lock. */
    private void name() {
        GraphQLSharedCachePartitioner partitioner = table.partitioner();
        String detail;
        Throwable cause = null;
        try {
            Object named = partitioner.partition(state);
            if (named != null) {
                partition = named;
                return;
            }
            detail = "returned null";
        } catch (RuntimeException e) {
            detail = "threw " + e;
            cause = e;
        }
        // the detail goes to the log, once for the execution; the exception is the generic error that the client gets
        LOG.error("The GraphQLSharedCachePartitioner {} {}, so the shared batch loaders of this execution cannot be used",
                partitioner.getClass().getName(), detail, cause);
        partitionFailure = new SharedPartitionException(cause);
    }

    /** The shared cache of the loader, which a subscription uses only when its configuration says so. */
    @Nullable
    private SharedLoaderStore<Object, Object> shared(DataLoaderTable.Entry entry) {
        return state.isSubscription() && !entry.sharedInSubscriptions() ? null : entry.shared();
    }

    @Nullable
    private DataLoaderOptions options(DataLoaderTable.Entry entry) {
        // a contributor may look a loader up before the operation is known to be a subscription, so the loader asks on each load
        DataLoaderOptions options = new ExecutionOptions(state);
        for (GraphQLDataLoaderOptionsCustomizer customizer : entry.customizers()) {
            DataLoaderOptions customized = customizer.customize(options);
            if (customized == null) {
                throw new IllegalStateException("The GraphQLDataLoaderOptionsCustomizer " + customizer.getClass().getName()
                        + " returned no options for the loader '" + entry.name() + "'");
            }
            options = customized;
        }
        return options;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static DataLoaderKey<?, ?> handleOf(Class<?> loaderInterface, Class<?> type) {
        if (loaderInterface == BatchLoader.class) {
            return DataLoaderKey.ofBatch((Class) type);
        }
        if (loaderInterface == BatchLoaderWithContext.class) {
            return DataLoaderKey.ofBatchWithContext((Class) type);
        }
        if (loaderInterface == MappedBatchLoader.class) {
            return DataLoaderKey.ofMapped((Class) type);
        }
        return DataLoaderKey.ofMappedWithContext((Class) type);
    }

    private static Class<?> declaredInterface(DataLoaderKey<?, ?> key) {
        for (Class<?> candidate : List.of(BatchLoader.class, BatchLoaderWithContext.class, MappedBatchLoader.class,
                MappedBatchLoaderWithContext.class)) {
            if (key.equals(handleOf(candidate, key.getBeanClass()))) {
                return candidate;
            }
        }
        throw new IllegalStateException("unreachable");
    }

    /**
     * The options of a loader of an execution: the defaults, with caching off once the operation is a subscription. Only a
     * getter is overridden, because the setters of {@code DataLoaderOptions} differ between java-dataloader 3.x and 6.x.
     */
    private static final class ExecutionOptions extends DataLoaderOptions {

        private final ExecutionState state;

        private ExecutionOptions(ExecutionState state) {
            this.state = state;
        }

        @Override
        public boolean cachingEnabled() {
            return !state.isSubscription() && super.cachingEnabled();
        }
    }

    private record Created(int[] indexes, DataLoader<?, ?>[] loaders) {
    }
}
