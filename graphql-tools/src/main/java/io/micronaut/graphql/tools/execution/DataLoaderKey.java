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
import io.micronaut.core.annotation.Internal;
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
 * <p>A misspelled class, a class that is no batch loader, and a key or value type that the bean does not have are compile
 * errors in Java and in Groovy with {@code @CompileStatic}. The lookup by name, {@code DataFetchingEnvironment#getDataLoader(String)},
 * stays: it is not checked before the application runs, and fails at the call when no loader has the name.</p>
 *
 * <p>In Kotlin the key and value types are inferred from the bean, so a use of the loader with other types is a compile error too
 * (a {@code DataLoader<String, String>} for a bean of {@code BatchLoader<Long, String>} is a return type mismatch).</p>
 *
 * <p>The factory is named after the interface that the key and value types are read from: {@link #ofBatch},
 * {@link #ofBatchWithContext}, {@link #ofMapped} and {@link #ofMappedWithContext}. A factory of an interface that the bean
 * does not implement is a compile error. A bean that implements several of the interfaces is served as the first of them, in
 * the order {@code MappedBatchLoaderWithContext}, {@code MappedBatchLoader}, {@code BatchLoaderWithContext},
 * {@code BatchLoader}. A factory of another interface that the bean does implement, for example {@code ofBatch} for a bean
 * that is served as a {@code MappedBatchLoader}, compiles, and the lookup rejects it at the call with an
 * {@link IllegalArgumentException} that names both interfaces.</p>
 *
 * <p>The library does not check the key and value types at run time: a raw {@code DataLoaderKey}, or an unchecked cast,
 * gets the loader of the bean with any key and value types, and the compiler cannot reject its use.</p>
 *
 * @param <K> the key type of the loader
 * @param <V> the value type of the loader
 */
public final class DataLoaderKey<K, V> {

    private final Class<?> beanClass;
    private final Class<?> loaderInterface;

    private DataLoaderKey(Class<?> beanClass, Class<?> loaderInterface) {
        this.beanClass = Objects.requireNonNull(beanClass, "beanClass");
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

    /**
     * The class of the batch loader bean that this handle names.
     *
     * @return the bean class, never null
     */
    @NonNull
    public Class<?> getBeanClass() {
        return beanClass;
    }

    /**
     * The loader of this execution, created on first use: the same loader that the lookup by the name of the bean returns.
     *
     * @param environment the environment of the field
     * @return the loader, never null
     * @throws IllegalArgumentException when no batch loader bean has the class of this handle, or when no data loaders are
     *                                  registered for the execution (see {@link #get(DataLoaderRegistry)})
     */
    @NonNull
    public DataLoader<K, V> get(@NonNull DataFetchingEnvironment environment) {
        DataLoaderRegistry registry = Objects.requireNonNull(environment, "environment").getDataLoaderRegistry();
        return registry instanceof Lookup lookup ? lookup.getDataLoader(this, environment) : get(registry);
    }

    /**
     * The loader of the execution that owns a registry. A resolver uses {@link #get(DataFetchingEnvironment)}: with an opt-in
     * dispatch strategy of graphql-java 25 and later, a load on a loader that was taken from the registry is not reported
     * to the strategy and is not dispatched by it.
     *
     * @param registry the registry of the execution
     * @return the loader, never null
     * @throws IllegalArgumentException when the registry is the one of this library and no batch loader bean has the class of
     *                                  this handle; or when the registry is not the one of this library, which is the case when
     *                                  the application has no batch loader bean and no {@code GraphQLContextContributor}, so that
     *                                  no data loaders are registered for the execution
     */
    @NonNull
    public DataLoader<K, V> get(@NonNull DataLoaderRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        if (registry instanceof Lookup lookup) {
            return lookup.getDataLoader(this);
        }
        throw new IllegalArgumentException("No data loaders are registered for this execution, so the DataLoaderKey of "
                + beanClass.getName() + " has no loader to return. The library creates the registry of an execution only when "
                + "the application has a batch loader bean or a GraphQLContextContributor. Fix: declare " + beanClass.getName()
                + " as a batch loader bean (for example @Singleton), or add a GraphQLContextContributor that registers its loader.");
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DataLoaderKey<?, ?> key && key.beanClass.equals(beanClass)
                && key.loaderInterface.equals(loaderInterface);
    }

    @Override
    public int hashCode() {
        return beanClass.hashCode();
    }

    @Override
    public String toString() {
        return "DataLoaderKey[" + beanClass.getName() + "]";
    }

    /** Implemented by the registry of the library: the lookup of a loader by its handle. Not for application code. */
    @Internal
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

        /**
         * The loader of a handle as the field of an environment gets it.
         *
         * @param key         the handle
         * @param environment the environment of the field
         * @param <K>         the key type
         * @param <V>         the value type
         * @return the loader, never null
         * @throws IllegalArgumentException when no batch loader bean has the class of the handle
         */
        @NonNull
        <K, V> DataLoader<K, V> getDataLoader(@NonNull DataLoaderKey<K, V> key, @NonNull DataFetchingEnvironment environment);
    }
}
