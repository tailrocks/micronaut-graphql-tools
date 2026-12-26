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
package io.micronaut.graphql.tools.config;

import io.micronaut.context.annotation.EachProperty;
import io.micronaut.context.annotation.Parameter;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;

import java.time.Duration;
import java.util.List;

/**
 * Makes the cache of one batch loader shared by all executions, under
 * {@value #PREFIX}{@code .<loader>}. The key is the name of the loader: its {@code @Named} qualifier, or the simple class name
 * with a lower-case first letter. Matching ignores case, {@code -}, {@code _} and {@code .}, so {@code category-loader} and
 * the environment variable form {@code CATEGORYLOADER} name {@code categoryLoader}. A loader without an entry keeps its
 * own cache for each execution.
 *
 * <p>An entry that is invalid, or names no loader, fails the startup. {@link #getScope()} and {@link #getMaxSize()} have no
 * default: sharing is a decision about who may see whose data, and the application states it.</p>
 *
 * <p>The entry named {@value #DEFAULT} is the default entry. It is not a loader name: it holds the settings for every loader whose
 * name matches a pattern of {@link #getAppliesTo()} and that has no entry of its own. A loader with an entry of its own never
 * takes anything from the default entry.</p>
 *
 * <p>With {@link #isValueCache()} the values are not kept by the library but by the {@code org.dataloader.ValueCache} bean of the
 * application that has the loader's name as its {@code @Named} qualifier, so the application's own invalidation keeps working.</p>
 */
@EachProperty(SharedDataLoaderConfiguration.PREFIX)
public class SharedDataLoaderConfiguration {

    /** The prefix of the entries: {@value}. */
    public static final String PREFIX = GraphQLToolsConfiguration.PREFIX + ".execution.shared-data-loaders";

    /** The name of the default entry, which is not the name of a loader: {@value}. */
    public static final String DEFAULT = "default";

    /** The value of {@link #getScope()} for a cache that every caller shares: {@value}. */
    public static final String SCOPE_GLOBAL = "global";

    /** The value of {@link #getScope()} for a cache that is split by a partition of the caller, such as a tenant: {@value}. */
    public static final String SCOPE_PARTITIONED = "partitioned";

    private final String name;
    private String scope;
    private Integer maxSize;
    private Duration timeToLive;
    private boolean allowContext;
    private boolean inSubscriptions;
    private List<String> appliesTo;
    private boolean valueCache;

    /**
     * @param name the name of the entry, as written in the property key
     */
    public SharedDataLoaderConfiguration(@Parameter String name) {
        this.name = name;
    }

    /**
     * @return the name of the entry, as written in the property key
     */
    @NonNull
    public String getName() {
        return name;
    }

    /**
     * @return who shares the cache: {@code global}, or {@code null} when it is not set
     */
    @Nullable
    public String getScope() {
        return scope;
    }

    /**
     * Sets who shares the cache. Required, no default. {@code global}: one cache for every execution of the application,
     * for values that do not depend on the caller (reference data). The cache hands the value that one caller loaded to every other
     * caller, so the loader must not return data that depends on who asks, and its key must be the whole identity of the value.
     * {@code partitioned}: one cache for each partition of the caller, such as a tenant, named by the one
     * {@code GraphQLSharedCachePartitioner} bean, which the application must have or the startup fails. A value is then shared
     * only between executions of one partition. Both scopes share a value between callers of the same cache, so neither suits data
     * that depends on who asks within a partition.
     *
     * @param scope {@code global} or {@code partitioned}
     */
    public void setScope(@Nullable String scope) {
        this.scope = scope;
    }

    /**
     * @return the maximum number of cached values, or {@code null} when it is not set
     */
    @Nullable
    public Integer getMaxSize() {
        return maxSize;
    }

    /**
     * Sets the maximum number of values the cache keeps; the least recently used value leaves first. Loads that are in progress
     * are not counted. Required, must be greater than zero.
     *
     * @param maxSize the maximum number of values
     */
    public void setMaxSize(@Nullable Integer maxSize) {
        this.maxSize = maxSize;
    }

    /**
     * @return how long a value stays in the cache, or {@code null} for as long as the size allows
     */
    @Nullable
    public Duration getTimeToLive() {
        return timeToLive;
    }

    /**
     * Sets how long a value stays in the cache, counted from the moment its load completes. A duration such as {@code 5m}.
     * Must be greater than zero. Default: none, a value stays until it is evicted for size.
     *
     * @param timeToLive the duration, or {@code null} for none
     */
    public void setTimeToLive(@Nullable Duration timeToLive) {
        this.timeToLive = timeToLive;
    }

    /**
     * @return whether a loader that receives the execution context may be shared
     */
    public boolean isAllowContext() {
        return allowContext;
    }

    /**
     * Sets whether a loader that receives the execution context ({@code BatchLoaderWithContext} or
     * {@code MappedBatchLoaderWithContext}) may be shared. Such a loader is built to depend on the caller, so the startup fails
     * unless this is {@code true}. The batch function that loads a value runs with the context of the execution that
     * started the load, and the key contexts of the other callers are not passed to it. Default: {@code false}.
     *
     * @param allowContext whether to accept a loader that receives the context
     */
    public void setAllowContext(boolean allowContext) {
        this.allowContext = allowContext;
    }

    /**
     * @return whether the loader is shared in subscription operations
     */
    public boolean isInSubscriptions() {
        return inSubscriptions;
    }

    /**
     * Sets whether the shared cache also serves subscription operations. The loader of a subscription event has no cache of its
     * own by design, so that every event sees fresh data; a shared cache with a time to live would hand a later event an
     * earlier value. Default: {@code false}, a subscription does not use the shared cache.
     *
     * @param inSubscriptions whether subscriptions use the shared cache
     */
    public void setInSubscriptions(boolean inSubscriptions) {
        this.inSubscriptions = inSubscriptions;
    }

    /**
     * @return the patterns of the loader names that the default entry covers, or {@code null} when it is not set
     */
    @Nullable
    public List<String> getAppliesTo() {
        return appliesTo;
    }

    /**
     * Sets the loaders that the default entry (the entry named {@value #DEFAULT}) covers: a list of loader names, in which {@code *}
     * stands for any run of characters, such as {@code [product*, brand]}, or {@code ["*"]} for every loader. A loader is shared
     * by the default entry when its name matches a pattern and it has no entry of its own. Matching ignores case and the characters
     * {@code -}, {@code _} and {@code .}, as the name of an entry does. Required for the default entry, so that nothing is shared
     * by accident, and any other entry that sets it fails the startup. Every pattern must match a loader, or the startup fails.
     *
     * @param appliesTo the patterns of the loader names
     */
    public void setAppliesTo(@Nullable List<String> appliesTo) {
        this.appliesTo = appliesTo;
    }

    /**
     * @return whether the values of the loader live in an application {@code ValueCache}
     */
    public boolean isValueCache() {
        return valueCache;
    }

    /**
     * Sets whether the store of the shared cache is a {@code org.dataloader.ValueCache} bean of the application, the one with
     * the loader's name as its {@code @Named} qualifier (the name that the entry matches, written as the loader bean has it), instead
     * of the cache that the library keeps in memory. The library still joins the executions that load one key at the same time,
     * dispatches and handles failures; the application owns the size, the expiry and the places where the values live. The entry
     * then needs {@code scope: global} and must not set {@code max-size} or {@code time-to-live}, because the cache bounds itself. A
     * missing bean fails the startup. Valid on the entry {@value #DEFAULT} too: each loader that it covers resolves its own bean.
     * Default: {@code false}.
     *
     * @param valueCache whether the application's {@code ValueCache} is the store
     */
    public void setValueCache(boolean valueCache) {
        this.valueCache = valueCache;
    }

}
