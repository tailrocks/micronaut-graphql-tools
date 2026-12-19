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

import io.micronaut.graphql.tools.internal.RequiresLibraryGraphQL;
import io.micronaut.context.BeanContext;
import io.micronaut.core.annotation.AnnotationUtil;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.order.OrderUtil;
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ExecutionConfiguration;
import io.micronaut.graphql.tools.config.SharedDataLoaderConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;
import io.micronaut.graphql.tools.internal.exceptions.configuration.ExecutionSetupException;
import io.micronaut.graphql.tools.internal.execution.shared.SharedLoaderStore;
import io.micronaut.graphql.tools.internal.observer.BatchHandles;
import io.micronaut.graphql.tools.internal.observer.BatchObserver;
import io.micronaut.graphql.tools.internal.execution.shared.SharedLoaders;
import io.micronaut.inject.AdvisedBeanType;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.scheduling.executor.ExecutorConfiguration;
import io.micronaut.scheduling.executor.ExecutorSelector;
import jakarta.inject.Singleton;
import org.dataloader.BatchLoader;
import org.dataloader.BatchLoaderWithContext;
import org.dataloader.MappedBatchLoader;
import org.dataloader.MappedBatchLoaderWithContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;

/**
 * The batch loader beans of the application, found once at startup from the bean definitions (compile-time metadata, no
 * reflection): each has a name and an index, and the key and value types of its generic type arguments. The per-execution
 * registry creates a {@code DataLoader} from an entry on first use.
 */
@Internal
@Singleton
@RequiresLibraryGraphQL
public final class DataLoaderTable {

    private static final GraphQLDataLoaderOptionsCustomizer[] NO_CUSTOMIZERS = new GraphQLDataLoaderOptionsCustomizer[0];

    private final BeanContext beanContext;
    private final Entry[] entries;
    private final Map<String, Entry> byName;
    private final Map<Class<?>, Entry> byType;
    private final Set<Class<?>> ambiguousTypes;
    private final boolean statistics;
    @Nullable
    private final GraphQLSharedCachePartitioner partitioner;

    DataLoaderTable(BeanContext beanContext, GraphQLToolsConfiguration configuration, List<GraphQLDataLoaderOptionsCustomizer> customizers,
                    List<SharedDataLoaderConfiguration> sharedConfigurations, List<GraphQLSharedLoaderListener> listeners,
                    List<GraphQLSharedCachePartitioner> partitioners, List<BatchObserver> batchObservers) {
        this.partitioner = partitioners.size() == 1 ? partitioners.get(0) : null;
        this.beanContext = beanContext;
        this.statistics = configuration.getExecution().isDataLoaderStatistics();
        boolean timing = configuration.getExecution().isDataLoaderTiming() && !batchObservers.isEmpty();
        Map<BeanDefinition<?>, Kind> kinds = new LinkedHashMap<>();
        // a bean that implements several interfaces is served as the first of them, in this order
        for (Kind kind : new Kind[] {Kind.MAPPED_WITH_CONTEXT, Kind.MAPPED, Kind.BATCH_WITH_CONTEXT, Kind.BATCH}) {
            for (BeanDefinition<?> definition : beanContext.getBeanDefinitions(kind.type)) {
                kinds.putIfAbsent(definition, kind);
            }
        }
        List<GraphQLDataLoaderOptionsCustomizer> sorted = new ArrayList<>(customizers);
        OrderUtil.sort(sorted);
        Map<String, List<GraphQLDataLoaderOptionsCustomizer>> customizersByName = new HashMap<>();
        for (GraphQLDataLoaderOptionsCustomizer customizer : sorted) {
            customizersByName.computeIfAbsent(String.valueOf(customizer.getLoaderName()), name -> new ArrayList<>()).add(customizer);
        }
        Map<String, SharedDataLoaderConfiguration> shared = SharedLoaders.byName(sharedConfigurations);
        SharedLoaders.DefaultEntry defaultEntry = SharedLoaders.takeDefault(shared);
        SharedLoaders.rejectAmbiguous(kinds.keySet().stream().map(DataLoaderTable::nameOf).toList(), shared);
        String defaultExecutor = configuration.getExecution().getDataLoaderExecutor();
        if (defaultExecutor == null || defaultExecutor.isBlank() || defaultExecutor.equals(ExecutionConfiguration.NO_EXECUTOR)) {
            defaultExecutor = null;
        }
        List<Entry> list = new ArrayList<>(kinds.size());
        Map<String, Entry> names = new HashMap<>();
        Map<Class<?>, Entry> types = new HashMap<>();
        Set<Class<?>> ambiguous = new java.util.HashSet<>();
        for (Map.Entry<BeanDefinition<?>, Kind> found : kinds.entrySet()) {
            BeanDefinition<?> definition = found.getKey();
            Kind kind = found.getValue();
            List<Argument<?>> arguments = definition.getTypeArguments(kind.type);
            Argument<?> key = arguments.size() == 2 ? arguments.get(0) : Argument.OBJECT_ARGUMENT;
            Argument<?> value = arguments.size() == 2 ? arguments.get(1) : Argument.OBJECT_ARGUMENT;
            String name = nameOf(definition);
            List<GraphQLDataLoaderOptionsCustomizer> own = customizersByName.remove(name);
            GraphQLDataLoaderOptionsCustomizer[] customizerArray = own == null ? NO_CUSTOMIZERS : own.toArray(NO_CUSTOMIZERS);
            SharedDataLoaderConfiguration sharedConfiguration = shared.remove(SharedLoaders.normalized(name));
            if (sharedConfiguration == null && defaultEntry != null && defaultEntry.covers(name)) {
                sharedConfiguration = defaultEntry.configuration();
            }
            SharedLoaderStore<Object, Object> store = sharedConfiguration == null ? null
                    : SharedLoaders.store(sharedConfiguration, name, kind == Kind.BATCH_WITH_CONTEXT || kind == Kind.MAPPED_WITH_CONTEXT,
                            definition.getBeanType().getName(), customizerArray, listeners, partitioners, beanContext);
            Entry entry = new Entry(list.size(), name, kind, definition, key, value, customizerArray, store,
                    sharedConfiguration != null && sharedConfiguration.isInSubscriptions(),
                    sharedConfiguration != null && SharedLoaders.partitioned(sharedConfiguration),
                    timing ? BatchHandles.of(name, batchObservers) : null, executorOf(definition, name, defaultExecutor, beanContext));
            Entry other = names.putIfAbsent(entry.name(), entry);
            if (other != null) {
                throw new ExecutionSetupException(BindingCode.DUPLICATE_DATA_LOADER, "Two batch loader beans are named '" + entry.name()
                        + "': " + declaredType(other.definition()).getName() + " and " + declaredType(definition).getName()
                        + ". The name is the @Named qualifier of the bean, or else the simple class name with a lower-case first "
                        + "letter. Fix: give one of them a different @Named qualifier.");
            }
            for (Class<?> type : new java.util.LinkedHashSet<>(List.of(declaredType(definition), definition.getBeanType()))) {
                if (types.putIfAbsent(type, entry) != null) {
                    ambiguous.add(type);
                }
            }
            list.add(entry);
        }
        if (defaultEntry != null) {
            List<String> unmatched = defaultEntry.unmatched(list.stream().map(Entry::name).toList());
            if (!unmatched.isEmpty()) {
                throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, SharedLoaders.PREFIX + "."
                        + defaultEntry.configuration().getName() + ".applies-to has the pattern '" + unmatched.get(0)
                        + "', which matches no batch loader bean. " + known(list)
                        + " Fix: write a name of a loader, as written in its @Named qualifier or its class name, with * for any run of characters.");
            }
        }
        if (!shared.isEmpty()) {
            SharedDataLoaderConfiguration unknown = shared.values().iterator().next();
            throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, SharedLoaders.PREFIX + "." + unknown.getName()
                    + " is for a loader that no batch loader bean is named. " + known(list)
                    + " Fix: use the name of a loader, as written in its @Named qualifier or its class name, as the key.");
        }
        if (!customizersByName.isEmpty()) {
            String unknown = customizersByName.keySet().iterator().next();
            throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, "A GraphQLDataLoaderOptionsCustomizer ("
                    + customizersByName.get(unknown).get(0).getClass().getName() + ") is for the loader '" + unknown
                    + "', and no batch loader bean has that name. " + known(list) + " Fix: return the name of a loader from getLoaderName().");
        }
        this.entries = list.toArray(new Entry[0]);
        SharedLoaders.log(list.stream().filter(entry -> entry.shared() != null).map(Entry::name).toList());
        this.byName = Map.copyOf(names);
        this.byType = Map.copyOf(types);
        this.ambiguousTypes = Set.copyOf(ambiguous);
    }

    /** @return whether the batches of each execution are counted ({@code micronaut.graphql.tools.execution.data-loader-statistics}) */
    boolean statistics() {
        return statistics;
    }

    /** @return whether the application has no batch loader bean */
    public boolean isEmpty() {
        return entries.length == 0;
    }

    Entry entry(int index) {
        return entries[index];
    }

    Entry entry(String name) {
        return byName.get(name);
    }

    /**
     * Drops keys from the shared cache of a loader, in every partition. For a loader whose store is an application {@code ValueCache}
     * the call returns after the cache has deleted the keys.
     *
     * @param name the name of the loader
     * @param keys the loader keys
     * @throws IllegalArgumentException when no loader has the name, or the loader is not shared
     * @throws IllegalStateException    when the {@code ValueCache} of the loader failed to delete a key
     */
    public void invalidateKeys(String name, Collection<?> keys) {
        Set<Object> copy = new HashSet<>(keys);
        SharedLoaderStore<Object, Object> store = sharedStore(name);
        if (!copy.isEmpty()) {
            store.invalidateKeys(copy, ContextualBatchLoaders::unwrapKey);
        }
    }

    /**
     * Drops every key of the shared cache of a loader. For a loader whose store is an application {@code ValueCache} the call
     * returns after the cache has been cleared.
     *
     * @param name the name of the loader
     * @throws IllegalArgumentException when no loader has the name, or the loader is not shared
     * @throws IllegalStateException    when the {@code ValueCache} of the loader failed to clear
     */
    public void invalidateAll(String name) {
        sharedStore(name).invalidateAll();
    }

    /**
     * Drops every key of every shared cache. A failure of one cache does not stop the others; the first failure is thrown at the end.
     *
     * @throws IllegalStateException when the {@code ValueCache} of a loader failed to clear
     */
    public void invalidateAll() {
        RuntimeException failure = null;
        for (Entry entry : entries) {
            if (entry.shared() != null) {
                try {
                    entry.shared().invalidateAll();
                } catch (RuntimeException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private SharedLoaderStore<Object, Object> sharedStore(String name) {
        Entry entry = byName.get(name);
        if (entry == null) {
            throw new IllegalArgumentException("No batch loader is named '" + name + "'. The loaders that exist are: "
                    + names(Arrays.asList(entries), false) + ".");
        }
        if (entry.shared() == null) {
            throw new IllegalArgumentException("The loader '" + name + "' is not shared, so it has no cache to invalidate. The shared loaders are: "
                    + names(Arrays.asList(entries), true) + ".");
        }
        return entry.shared();
    }

    private static List<String> names(List<Entry> list, boolean onlyShared) {
        List<String> names = new ArrayList<>();
        for (Entry entry : list) {
            if (!onlyShared || entry.shared() != null) {
                names.add(entry.name());
            }
        }
        Collections.sort(names);
        return names;
    }

    /**
     * The entry of the batch loader bean of a class.
     *
     * @param type the class as the application wrote it
     * @return the entry, or null when no batch loader bean has the class
     */
    @Nullable
    Entry entry(Class<?> type) {
        if (ambiguousTypes.contains(type)) {
            List<String> several = new ArrayList<>();
            for (Entry entry : entries) {
                if (declaredType(entry.definition()) == type || entry.definition().getBeanType() == type) {
                    several.add(entry.describe());
                }
            }
            throw new IllegalArgumentException("Several batch loader beans have the class " + type.getName() + ", so its DataLoaderKey "
                    + "cannot pick one: " + String.join("; ", several) + ". Fix: look the loader up by its name.");
        }
        return byType.get(type);
    }

    /** @return the one partitioner bean, or null when the application has none or several (then no loader is partitioned: the startup failed) */
    @Nullable
    GraphQLSharedCachePartitioner partitioner() {
        return partitioner;
    }

    BeanContext beanContext() {
        return beanContext;
    }

    /**
     * Picks the loader that a resolver parameter {@code DataLoader<K, V>} gets.
     *
     * @param name     the {@code @Named} value of the parameter, or null
     * @param key      the key type of the parameter
     * @param value    the value type of the parameter
     * @param location where the parameter is, for the message
     * @return the index of the loader
     * @throws ExecutionSetupException with code {@code data-loader-not-found}
     */
    public int resolve(String name, Argument<?> key, Argument<?> value, String location) {
        if (name != null) {
            Entry entry = byName.get(name);
            if (entry == null) {
                throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, location + " is named '" + name
                        + "', and no batch loader bean has that name. " + known());
            }
            if (!matches(entry, key, value)) {
                throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, location + " is DataLoader<" + typeName(key)
                        + ", " + typeName(value) + "> and is named '" + name + "', but that loader is " + entry.describe()
                        + ". Fix: declare the parameter with the types of the loader.");
            }
            return entry.index();
        }
        Entry found = null;
        List<String> several = new ArrayList<>();
        for (Entry entry : entries) {
            if (matches(entry, key, value)) {
                if (found == null) {
                    found = entry;
                }
                several.add(entry.describe());
            }
        }
        if (found == null) {
            throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, location + " is DataLoader<" + typeName(key)
                    + ", " + typeName(value) + ">, and no batch loader bean has these key and value types. " + known()
                    + " Fix: register a BatchLoader, BatchLoaderWithContext, MappedBatchLoader or MappedBatchLoaderWithContext bean "
                    + "with these types.");
        }
        if (several.size() > 1) {
            throw new ExecutionSetupException(BindingCode.DATA_LOADER_NOT_FOUND, location + " is DataLoader<" + typeName(key)
                    + ", " + typeName(value) + ">, and " + several.size() + " batch loader beans have these key and value types: "
                    + String.join("; ", several) + ". Fix: name the loader with @Named(\"<name>\") on the parameter.");
        }
        return found.index();
    }

    /**
     * The names that a by-name lookup can use.
     *
     * @param registered the names of the loaders that a contributor registered in the registry
     * @return a sentence that lists the names, sorted
     */
    String names(Set<String> registered) {
        TreeSet<String> names = new TreeSet<>(byName.keySet());
        names.addAll(registered);
        return names.isEmpty() ? "The application has no batch loader bean and no registered loader."
                : "The loaders that exist are: " + String.join(", ", names) + ".";
    }

    /**
     * The sentence for a handle whose class is no batch loader bean.
     *
     * @param type the class of the handle
     * @return the message
     */
    String unknownType(Class<?> type) {
        return "No batch loader bean of " + type.getName() + " exists, so its DataLoaderKey has no loader. " + known()
                + " Fix: declare the class as a bean (for example @Singleton) that implements BatchLoader, BatchLoaderWithContext, "
                + "MappedBatchLoader or MappedBatchLoaderWithContext.";
    }

    private String known() {
        return known(Arrays.asList(entries));
    }

    private static String known(List<Entry> entries) {
        if (entries.isEmpty()) {
            return "The application has no batch loader bean.";
        }
        List<String> described = new ArrayList<>();
        for (Entry entry : entries) {
            described.add(entry.describe());
        }
        return "The batch loader beans are: " + String.join("; ", described) + ".";
    }

    private static boolean matches(Entry entry, Argument<?> key, Argument<?> value) {
        return typeName(entry.key()).equals(typeName(key)) && typeName(entry.value()).equals(typeName(value));
    }

    private static String typeName(Argument<?> argument) {
        return argument.getTypeString(false);
    }

    /**
     * Reads {@code @ExecuteOn} of the loader bean from its metadata and looks the executor up by name through the
     * {@link ExecutorSelector}, as {@link FieldExecutors} does for a field; a loader without the annotation gets the executor of
     * {@code data-loader-executor}. The selector is looked up only for a loader that needs an executor.
     *
     * @return the executor that runs the batch function, or null when it runs inline
     * @throws ExecutionSetupException with code {@code unknown-executor} when the name matches no executor bean
     */
    @Nullable
    private static Executor executorOf(BeanDefinition<?> definition, String loader, @Nullable String defaultName, BeanContext context) {
        String annotated = definition.getAnnotationMetadata().stringValue(ExecuteOn.class).orElse(null);
        if (annotated != null) {
            return select(annotated, "@ExecuteOn(\"" + annotated + "\") on the batch loader '" + loader + "' ("
                    + declaredType(definition).getName() + ")", "", context);
        }
        return defaultName == null ? null : select(defaultName, GraphQLToolsConfiguration.EXECUTION_DATA_LOADER_EXECUTOR
                + " is '" + defaultName + "'", " It applies to every batch loader without @ExecuteOn, here '" + loader + "'.", context);
    }

    private static Executor select(String name, String subject, String about, BeanContext context) {
        if (name.equals(TaskExecutors.SCHEDULED)) {
            throw new ExecutionSetupException(BindingCode.UNKNOWN_EXECUTOR, subject + ", which names the executor of scheduled tasks, "
                    + "and that does not run work. Use 'blocking', 'io', 'virtual' (JDK 21 and later) or an executor configured under "
                    + ExecutorConfiguration.PREFIX + "." + about);
        }
        return context.getBean(ExecutorSelector.class).select(name).orElseThrow(() -> new ExecutionSetupException(BindingCode.UNKNOWN_EXECUTOR,
                LibraryGraphQLInvocation.unknownExecutor(subject, name, context,
                        "Use one of them, or configure '" + name + "' under " + ExecutorConfiguration.PREFIX + "." + about)));
    }

    private static String nameOf(BeanDefinition<?> definition) {
        String named = definition.getAnnotationMetadata().stringValue(AnnotationUtil.NAMED).orElse(null);
        if (named != null && !named.isEmpty()) {
            return named;
        }
        String simple = declaredType(definition).getSimpleName();
        return Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
    }

    /**
     * The class the application wrote: the type that an AOP advice (for example {@code @NewSpan}) subclasses is not its name.
     *
     * @param definition the definition of the loader bean
     * @return the declared class of the bean
     */
    static Class<?> declaredType(BeanDefinition<?> definition) {
        return definition instanceof AdvisedBeanType<?> advised ? advised.getInterceptedType() : definition.getBeanType();
    }

    /** The batch loader interface that a bean implements. */
    enum Kind {
        BATCH(BatchLoader.class),
        BATCH_WITH_CONTEXT(BatchLoaderWithContext.class),
        MAPPED(MappedBatchLoader.class),
        MAPPED_WITH_CONTEXT(MappedBatchLoaderWithContext.class);

        private final Class<?> type;

        Kind(Class<?> type) {
            this.type = type;
        }

        Class<?> type() {
            return type;
        }

        boolean mapped() {
            return this == MAPPED || this == MAPPED_WITH_CONTEXT;
        }
    }

    /**
     * One batch loader bean.
     *
     * @param index      the position in the table
     * @param name       the name of the loader in the {@code DataLoaderRegistry}
     * @param kind       the batch loader interface of the bean
     * @param definition the bean definition
     * @param key        the key type
     * @param value      the value type
     * @param customizers the options customizers of this loader, in order
     * @param shared      the cache that the executions share for this loader, or null
     * @param sharedInSubscriptions whether a subscription operation uses the shared cache
     * @param partitioned whether the shared cache is split by the partition of the execution
     * @param timing      what observes the batches of this loader, or null when the timing is off
     * @param executor    the executor that runs the batch function, or null when it runs inline
     */
    record Entry(int index, String name, Kind kind, BeanDefinition<?> definition, Argument<?> key, Argument<?> value,
                 GraphQLDataLoaderOptionsCustomizer[] customizers, @Nullable SharedLoaderStore<Object, Object> shared,
                 boolean sharedInSubscriptions, boolean partitioned, @Nullable BatchObserver.Handle timing,
                 @Nullable Executor executor) {

        /** @return the loader as a description for a message: its name and types */
        String describe() {
            return name + " (" + definition.getBeanType().getName() + ", DataLoader<" + typeName(key) + ", " + typeName(value) + ">)";
        }
    }

}
