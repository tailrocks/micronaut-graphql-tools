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
package io.micronaut.graphql.tools.internal.execution.shared;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.config.SharedDataLoaderConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;
import io.micronaut.graphql.tools.internal.exceptions.configuration.ExecutionSetupException;
import org.dataloader.DataLoaderOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Validates the configuration of the shared caches of batch loaders at startup and builds their stores. */
@Internal
public final class SharedLoaders {

    public static final String PREFIX = SharedDataLoaderConfiguration.PREFIX;

    /** The longest time to live: it is converted to nanoseconds, which holds about 292 years. */
    private static final Duration MAX_TIME_TO_LIVE = Duration.ofNanos(Long.MAX_VALUE);

    private static final Logger LOG = LoggerFactory.getLogger(SharedLoaders.class);

    private SharedLoaders() {
    }

    /**
     * @param name a loader name or the name of an entry
     * @return the name without case, {@code -}, {@code _} and {@code .}, so that kebab-case, camelCase and environment variable forms meet
     */
    public static String normalized(String name) {
        StringBuilder builder = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c != '-' && c != '_' && c != '.') {
                builder.append(Character.toLowerCase(c));
            }
        }
        return builder.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * @param configurations the entries
     * @return the entries by their normalized name
     */
    public static Map<String, SharedDataLoaderConfiguration> byName(List<SharedDataLoaderConfiguration> configurations) {
        Map<String, SharedDataLoaderConfiguration> byName = new TreeMap<>();
        for (SharedDataLoaderConfiguration configuration : configurations) {
            SharedDataLoaderConfiguration other = byName.putIfAbsent(normalized(configuration.getName()), configuration);
            if (other != null) {
                throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, PREFIX + "." + configuration.getName() + " and " + PREFIX + "."
                        + other.getName() + " name the same loader. Fix: keep one of them.");
            }
        }
        return byName;
    }

    /**
     * Fails when two loader beans have one normalized name that an entry names, because the entry would pick one of them.
     *
     * @param loaderNames    the names of the loader beans
     * @param configurations the entries by their normalized name
     */
    public static void rejectAmbiguous(List<String> loaderNames, Map<String, SharedDataLoaderConfiguration> configurations) {
        Map<String, String> seen = new HashMap<>();
        for (String loader : loaderNames) {
            String key = normalized(loader);
            String other = seen.putIfAbsent(key, loader);
            if (other != null && configurations.containsKey(key)) {
                throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, PREFIX + "." + configurations.get(key).getName()
                        + " matches the loaders '" + other + "' and '" + loader + "', which differ only in case or separators. "
                        + "Fix: give one of the loaders another @Named qualifier.");
            }
        }
    }

    /**
     * Validates the entry of one loader and builds its cache.
     *
     * @param configuration the entry
     * @param loader        the name of the loader
     * @param contextual    whether the loader receives the execution context
     * @param beanType      the class name of the loader bean, for the message
     * @param customizers   the options customizers of the loader
     * @param listeners     the observers of the cache
     * @param partitioners  the partitioner beans of the application
     * @return the cache
     */
    public static SharedLoaderStore<Object, Object> store(SharedDataLoaderConfiguration configuration, String loader, boolean contextual,
                                                          String beanType, GraphQLDataLoaderOptionsCustomizer[] customizers,
                                                          List<GraphQLSharedLoaderListener> listeners,
                                                          List<GraphQLSharedCachePartitioner> partitioners) {
        String key = PREFIX + "." + configuration.getName();
        String scope = configuration.getScope();
        if (scope == null) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".scope is not set for the loader '" + loader
                    + "'. Sharing hands the value that one caller loaded to the others, so the scope has no default. Fix: set "
                    + key + ".scope=global for values that do not depend on the caller.");
        }
        if (!SharedDataLoaderConfiguration.SCOPE_GLOBAL.equalsIgnoreCase(scope) && !partitioned(configuration)) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".scope is '" + scope + "', which is not a scope. Fix: use '"
                    + SharedDataLoaderConfiguration.SCOPE_GLOBAL + "' or '" + SharedDataLoaderConfiguration.SCOPE_PARTITIONED + "'.");
        }
        Integer maxSize = configuration.getMaxSize();
        if (maxSize == null || maxSize <= 0) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".max-size is " + (maxSize == null ? "not set" : maxSize)
                    + " for the loader '" + loader + "'; a shared cache is bounded. Fix: set " + key + ".max-size to a number greater than zero.");
        }
        Duration ttl = configuration.getTimeToLive();
        if (ttl != null && (ttl.isNegative() || ttl.isZero())) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".time-to-live is " + ttl + ", and must be greater than zero. "
                    + "Fix: set a duration such as 5m, or remove it to keep a value until the size evicts it.");
        }
        if (ttl != null && ttl.compareTo(MAX_TIME_TO_LIVE) > 0) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".time-to-live is " + ttl + ", which is more than the longest "
                    + "duration a cache can keep a value (" + MAX_TIME_TO_LIVE.toDays() + " days). Fix: set a shorter duration such as 5m, or "
                    + "remove it to keep a value until the size evicts it.");
        }
        if (contextual && !configuration.isAllowContext()) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONTEXT, "The loader '" + loader + "' ("
                    + beanType + ") receives the execution context, so its values may depend on who asks, "
                    + "and a shared cache would hand them to every caller. Fix: use a loader that does not take the context, or set "
                    + key + ".allow-context=true if the values do not depend on it.");
        }
        if (partitioned(configuration) && partitioners.size() != 1) {
            throw failure(BindingCode.SHARED_DATA_LOADER_PARTITIONER, key + ".scope is 'partitioned' for the loader '" + loader
                    + "', which needs exactly one GraphQLSharedCachePartitioner bean to name the partition of each execution, and the application has "
                    + (partitioners.isEmpty() ? "none" : partitioners.size() + ": "
                    + String.join(", ", partitioners.stream().map(partitioner -> partitioner.getClass().getName()).sorted().toList()))
                    + ". Fix: register " + (partitioners.isEmpty() ? "a bean that implements" : "only one bean of")
                    + " GraphQLSharedCachePartitioner, or use scope=global for values that do not depend on the caller.");
        }
        probe(key, loader, customizers);
        return new SharedLoaderStore<>(loader, maxSize, ttl, System::nanoTime, listeners);
    }

    /**
     * @param configuration an entry
     * @return whether the entry names the partitioned scope
     */
    public static boolean partitioned(SharedDataLoaderConfiguration configuration) {
        return SharedDataLoaderConfiguration.SCOPE_PARTITIONED.equalsIgnoreCase(configuration.getScope());
    }

    /** Applies the customizers to fresh options once; this calls the code of the customizers at startup. */
    private static void probe(String key, String loader, GraphQLDataLoaderOptionsCustomizer[] customizers) {
        DataLoaderOptions options = new DataLoaderOptions();
        for (GraphQLDataLoaderOptionsCustomizer customizer : customizers) {
            try {
                DataLoaderOptions customized = customizer.customize(options);
                if (customized != null) {
                    options = customized;
                }
            } catch (RuntimeException e) {
                throw failure(BindingCode.SHARED_DATA_LOADER_OPTIONS, "The GraphQLDataLoaderOptionsCustomizer " + customizer.getClass().getName()
                        + " threw " + e + " when the startup applied it to the shared loader '" + loader + "' to check its options. "
                        + "Fix: make customize() work without an execution, or leave the loader unshared.");
            }
        }
        String problem = null;
        if (!options.cachingEnabled()) {
            problem = "turn caching off";
        } else if (options.cacheKeyFunction().isPresent()) {
            problem = "set a cache key function";
        } else if (options.cacheMap().isPresent()) {
            problem = "set a cache map";
        }
        if (problem != null) {
            throw failure(BindingCode.SHARED_DATA_LOADER_OPTIONS, "The customizers of the shared loader '" + loader + "' " + problem
                    + ", and the shared cache needs the keys as they are and the cache of the loader on. Fix: remove that option, or "
                    + "remove " + key + " to keep the cache of each execution.");
        }
    }

    /**
     * Logs the loaders that have a shared cache.
     *
     * @param names the names of the loaders
     */
    public static void log(List<String> names) {
        if (!names.isEmpty() && LOG.isInfoEnabled()) {
            LOG.info("The batch loaders with a cache shared by all executions: {}", String.join(", ", names));
        }
    }

    private static ExecutionSetupException failure(BindingCode code, String message) {
        return new ExecutionSetupException(code, message);
    }

}
