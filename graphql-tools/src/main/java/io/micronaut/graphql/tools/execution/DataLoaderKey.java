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

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.NonNull;
import org.dataloader.BatchLoader;
import org.dataloader.BatchLoaderWithContext;
import org.dataloader.DataLoader;
import org.dataloader.DataLoaderRegistry;
import org.dataloader.MappedBatchLoader;
import org.dataloader.MappedBatchLoaderWithContext;

import java.util.Objects;

/**
 * A typed handle to the {@code DataLoader} of a batch loader bean. It is built from the class of the bean, so no loader
 * name is written as a string, and its key and value types are those of the bean's batch loader interface:
 *
 * <pre>{@code
 * DataLoader<Long, Author> loader = DataLoaderKey.ofBatch(AuthorLoader.class).get(environment);
 * }</pre>
 *
 * <p>A misspelled class, a class that is no batch loader, or a key or value type that the bean does not have, is a compile
 * error. The lookup by name, {@code DataFetchingEnvironment#getDataLoader(String)}, stays: it is not checked before the
 * application runs, and fails at the call when no loader has the name.</p>
 *
 * <p>The factory is named after the interface the bean implements, because the key and value types are read from it:
 * {@link #ofBatch}, {@link #ofBatchWithContext}, {@link #ofMapped} and {@link #ofMappedWithContext}. A bean that implements
 * several of the interfaces is served as the first of them, in the order {@code MappedBatchLoaderWithContext},
 * {@code MappedBatchLoader}, {@code BatchLoaderWithContext}, {@code BatchLoader}, and only the factory of that interface
 * accepts it.</p>
 *
 * @param <K> the key type of the loader
 * @param <V> the value type of the loader
 */
public final class DataLoaderKey<K, V> {

    private final Class<?> type;
    private final Class<?> loaderInterface;

    private DataLoaderKey(Class<?> type, Class<?> loaderInterface) {
        this.type = Objects.requireNonNull(type, "type");
        this.loaderInterface = loaderInterface;
    }

    /**
     * The handle of a {@code BatchLoader} bean.
     *
     * @param type the class of the bean
     * @param <K>  the key type, read from the class
     * @param <V>  the value type, read from the class
     * @return the handle
     */
    @NonNull
    public static <K, V> DataLoaderKey<K, V> ofBatch(@NonNull Class<? extends BatchLoader<K, V>> type) {
        return new DataLoaderKey<>(type, BatchLoader.class);
    }

    /**
     * The handle of a {@code BatchLoaderWithContext} bean.
     *
     * @param type the class of the bean
     * @param <K>  the key type, read from the class
     * @param <V>  the value type, read from the class
     * @return the handle
     */
    @NonNull
    public static <K, V> DataLoaderKey<K, V> ofBatchWithContext(@NonNull Class<? extends BatchLoaderWithContext<K, V>> type) {
        return new DataLoaderKey<>(type, BatchLoaderWithContext.class);
    }

    /**
     * The handle of a {@code MappedBatchLoader} bean.
     *
     * @param type the class of the bean
     * @param <K>  the key type, read from the class
     * @param <V>  the value type, read from the class
     * @return the handle
     */
    @NonNull
    public static <K, V> DataLoaderKey<K, V> ofMapped(@NonNull Class<? extends MappedBatchLoader<K, V>> type) {
        return new DataLoaderKey<>(type, MappedBatchLoader.class);
    }

    /**
     * The handle of a {@code MappedBatchLoaderWithContext} bean.
     *
     * @param type the class of the bean
     * @param <K>  the key type, read from the class
     * @param <V>  the value type, read from the class
     * @return the handle
     */
    @NonNull
    public static <K, V> DataLoaderKey<K, V> ofMappedWithContext(@NonNull Class<? extends MappedBatchLoaderWithContext<K, V>> type) {
        return new DataLoaderKey<>(type, MappedBatchLoaderWithContext.class);
    }

    /** @return the class of the batch loader bean */
    @NonNull
    public Class<?> getType() {
        return type;
    }

    /**
     * The loader of this execution, created on first use, the same loader that the lookup by its name returns.
     *
     * @param environment the environment of the field
     * @return the loader, never null
     * @throws IllegalArgumentException when the application has at least one loader bean or context contributor, so that the
     *                                  registry is the one of this library, and no batch loader bean has this class; the
     *                                  message names the class and the loaders that exist
     * @throws IllegalStateException    when the registry of the execution is not the one of this library, which is the case
     *                                  when the application has no loader bean and no context contributor
     */
    @NonNull
    public DataLoader<K, V> get(@NonNull DataFetchingEnvironment environment) {
        return get(environment.getDataLoaderRegistry());
    }

    /**
     * The loader of the execution that owns a registry.
     *
     * @param registry the registry of the execution
     * @return the loader, never null
     * @throws IllegalArgumentException when the registry is the one of this library and no batch loader bean has this class
     * @throws IllegalStateException    when the registry is not the one of this library, for example when the application has
     *                                  no loader bean and no context contributor
     */
    @NonNull
    public DataLoader<K, V> get(@NonNull DataLoaderRegistry registry) {
        if (registry instanceof Lookup lookup) {
            return lookup.getDataLoader(this);
        }
        throw new IllegalStateException("The DataLoaderRegistry of this execution is a " + registry.getClass().getName()
                + ", not the registry of the library, so the handle of " + type.getName() + " cannot be resolved. Fix: look the "
                + "loader up by its name, or let the library create the registry of the execution.");
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DataLoaderKey<?, ?> key && key.type.equals(type) && key.loaderInterface.equals(loaderInterface);
    }

    @Override
    public int hashCode() {
        return type.hashCode();
    }

    @Override
    public String toString() {
        return "DataLoaderKey[" + type.getName() + "]";
    }

    /** Implemented by the registry of the library: the lookup of a loader by its handle. Not for application code. */
    public interface Lookup {

        /**
         * The loader of a handle.
         *
         * @param key the handle
         * @param <K> the key type
         * @param <V> the value type
         * @return the loader, never null
         * @throws IllegalArgumentException when no batch loader bean has the class of the handle
         */
        @NonNull
        <K, V> DataLoader<K, V> getDataLoader(@NonNull DataLoaderKey<K, V> key);
    }
}
