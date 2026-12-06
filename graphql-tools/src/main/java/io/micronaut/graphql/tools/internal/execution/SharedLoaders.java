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

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.config.SharedDataLoaderConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;
import io.micronaut.graphql.tools.internal.exceptions.configuration.ExecutionSetupException;
import io.micronaut.inject.BeanDefinition;
import org.dataloader.DataLoaderOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Validates the configuration of the shared caches of batch loaders at startup and builds their stores. */
@Internal
final class SharedLoaders {

    static final String PREFIX = SharedDataLoaderConfiguration.PREFIX;

    private static final Logger LOG = LoggerFactory.getLogger(SharedLoaders.class);

    private SharedLoaders() {
    }

    /** @return the entry name without case, {@code -}, {@code _} and {@code .}, so that kebab-case, camelCase and environment variable forms meet */
    static String normalized(String name) {
        StringBuilder builder = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c != '-' && c != '_' && c != '.') {
                builder.append(Character.toLowerCase(c));
            }
        }
        return builder.toString().toLowerCase(Locale.ROOT);
    }

    static Map<String, SharedDataLoaderConfiguration> byName(List<SharedDataLoaderConfiguration> configurations) {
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

    /** A configured name that two loader beans share once normalized would share the cache of the wrong loader. */
    static void rejectAmbiguous(List<String> loaderNames, Map<String, SharedDataLoaderConfiguration> configurations) {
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

    static SharedLoaderStore<Object, Object> store(SharedDataLoaderConfiguration configuration, String loader, DataLoaderTable.Kind kind,
                                                   BeanDefinition<?> definition, GraphQLDataLoaderOptionsCustomizer[] customizers,
                                                   List<GraphQLSharedLoaderListener> listeners) {
        String key = PREFIX + "." + configuration.getName();
        String scope = configuration.getScope();
        if (scope == null) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".scope is not set for the loader '" + loader
                    + "'. Sharing hands the value that one caller loaded to the others, so the scope has no default. Fix: set "
                    + key + ".scope=global for values that do not depend on the caller.");
        }
        if (SharedDataLoaderConfiguration.SCOPE_PARTITIONED.equalsIgnoreCase(scope)) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".scope is 'partitioned', which is not available yet: a cache for each "
                    + "partition needs a way to name the partition of a caller. Fix: use '" + SharedDataLoaderConfiguration.SCOPE_GLOBAL
                    + "' for values that do not depend on the caller, or leave the loader unshared.");
        }
        if (!SharedDataLoaderConfiguration.SCOPE_GLOBAL.equalsIgnoreCase(scope)) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".scope is '" + scope + "', which is not a scope. Fix: use '"
                    + SharedDataLoaderConfiguration.SCOPE_GLOBAL + "'.");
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
        if ((kind == DataLoaderTable.Kind.BATCH_WITH_CONTEXT || kind == DataLoaderTable.Kind.MAPPED_WITH_CONTEXT)
                && !configuration.isAllowContext()) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONTEXT, "The loader '" + loader + "' ("
                    + definition.getBeanType().getName() + ") receives the execution context, so its values may depend on who asks, "
                    + "and a shared cache would hand them to every caller. Fix: use a loader that does not take the context, or set "
                    + key + ".allow-context=true if the values do not depend on it.");
        }
        probe(key, loader, customizers);
        return new SharedLoaderStore<>(loader, maxSize, ttl, System::nanoTime, listeners);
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

    static void log(List<DataLoaderTable.Entry> entries) {
        if (!LOG.isInfoEnabled()) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (DataLoaderTable.Entry entry : entries) {
            if (entry.shared() != null) {
                names.add(entry.name());
            }
        }
        if (!names.isEmpty()) {
            LOG.info("The batch loaders with a cache shared by all executions: {}", String.join(", ", names));
        }
    }

    private static ExecutionSetupException failure(BindingCode code, String message) {
        return new ExecutionSetupException(code, message);
    }

}
