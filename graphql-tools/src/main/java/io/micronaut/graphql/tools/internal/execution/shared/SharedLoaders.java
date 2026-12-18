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

import io.micronaut.context.BeanContext;
import io.micronaut.context.exceptions.NonUniqueBeanException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.config.SharedDataLoaderConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer;
import io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner;
import io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener;
import io.micronaut.graphql.tools.internal.exceptions.configuration.ExecutionSetupException;
import io.micronaut.inject.qualifiers.Qualifiers;
import org.dataloader.DataLoaderOptions;
import org.dataloader.ValueCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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
        for (SharedDataLoaderConfiguration configuration : configurations) {
            if (configuration.getAppliesTo() != null && !isDefault(configuration)) {
                String key = PREFIX + "." + configuration.getName();
                throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".applies-to is set, but only the entry " + PREFIX + "."
                        + SharedDataLoaderConfiguration.DEFAULT + " has an applies-to; the entry of a loader is named after the loader. "
                        + "Fix: remove " + key + ".applies-to, or move the settings to " + PREFIX + "." + SharedDataLoaderConfiguration.DEFAULT + ".");
            }
        }
        return byName;
    }

    /** @return whether the entry is the default entry, which holds the settings of the loaders that its {@code applies-to} names */
    private static boolean isDefault(SharedDataLoaderConfiguration configuration) {
        return normalized(configuration.getName()).equals(SharedDataLoaderConfiguration.DEFAULT);
    }

    /**
     * Takes the default entry out of the entries by name, because it names no loader.
     *
     * @param configurations the entries by their normalized name; the default entry is removed from it
     * @return the default entry, or {@code null} when the application has none
     */
    public static DefaultEntry takeDefault(Map<String, SharedDataLoaderConfiguration> configurations) {
        SharedDataLoaderConfiguration configuration = configurations.remove(SharedDataLoaderConfiguration.DEFAULT);
        return configuration == null ? null : new DefaultEntry(configuration);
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
     * @param beans         where the {@code ValueCache} bean of an entry with {@code value-cache} is looked up
     * @return the cache
     */
    public static SharedLoaderStore<Object, Object> store(SharedDataLoaderConfiguration configuration, String loader, boolean contextual,
                                                          String beanType, GraphQLDataLoaderOptionsCustomizer[] customizers,
                                                          List<GraphQLSharedLoaderListener> listeners,
                                                          List<GraphQLSharedCachePartitioner> partitioners, BeanContext beans) {
        try {
            return build(configuration, loader, contextual, beanType, customizers, listeners, partitioners, beans);
        } catch (ExecutionSetupException e) {
            if (!isDefault(configuration)) {
                throw e;
            }
            // the loader has no entry of its own: say why the default entry reaches it, and extend the one fix of the message
            String message = e.getMessage();
            int fix = message.lastIndexOf("Fix: ");
            String problem = fix < 0 ? message : message.substring(0, fix);
            String remedy = fix < 0 ? "" : stripEnd(message.substring(fix + "Fix: ".length())) + ", or ";
            String key = PREFIX + "." + configuration.getName();
            throw new ExecutionSetupException(e.getCode(), problem + "The default entry " + key + " applies to the loader '" + loader
                    + "' because its name matches " + key + ".applies-to. Fix: " + remedy + "narrow " + key
                    + ".applies-to so that it leaves the loader out, or give the loader an entry of its own.", e.getCause());
        }
    }

    private static String stripEnd(String sentence) {
        return sentence.endsWith(".") ? sentence.substring(0, sentence.length() - 1) : sentence;
    }

    private static SharedLoaderStore<Object, Object> build(SharedDataLoaderConfiguration configuration, String loader, boolean contextual,
                                                           String beanType, GraphQLDataLoaderOptionsCustomizer[] customizers,
                                                           List<GraphQLSharedLoaderListener> listeners,
                                                           List<GraphQLSharedCachePartitioner> partitioners, BeanContext beans) {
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
        if (configuration.isValueCache()) {
            return valueCacheStore(configuration, loader, contextual, beanType, customizers, listeners, beans);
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
        rejectContext(configuration, loader, contextual, beanType);
        if (partitioned(configuration) && partitioners.size() != 1) {
            throw failure(BindingCode.SHARED_DATA_LOADER_PARTITIONER, key + ".scope is 'partitioned' for the loader '" + loader
                    + "', which needs exactly one GraphQLSharedCachePartitioner bean to name the partition of each execution, and the application has "
                    + (partitioners.isEmpty() ? "none" : partitioners.size() + ": "
                    + String.join(", ", partitioners.stream().map(partitioner -> partitioner.getClass().getName()).sorted().toList()))
                    + ". Fix: register " + (partitioners.isEmpty() ? "a bean that implements" : "only one bean of")
                    + " GraphQLSharedCachePartitioner, or use scope=global for values that do not depend on the caller.");
        }
        probe(key, loader, customizers, false);
        return new LruSharedLoaderStore<>(loader, maxSize, ttl, System::nanoTime, listeners);
    }

    private static void rejectContext(SharedDataLoaderConfiguration configuration, String loader, boolean contextual, String beanType) {
        if (contextual && !configuration.isAllowContext()) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONTEXT, "The loader '" + loader + "' ("
                    + beanType + ") receives the execution context, so its values may depend on who asks, "
                    + "and a shared cache would hand them to every caller. Fix: use a loader that does not take the context, or set "
                    + PREFIX + "." + configuration.getName() + ".allow-context=true if the values do not depend on it.");
        }
    }

    /** The entry keeps its values in the {@code ValueCache} bean of the application that is named after the loader. */
    private static SharedLoaderStore<Object, Object> valueCacheStore(SharedDataLoaderConfiguration configuration, String loader,
                                                                     boolean contextual, String beanType,
                                                                     GraphQLDataLoaderOptionsCustomizer[] customizers,
                                                                     List<GraphQLSharedLoaderListener> listeners, BeanContext beans) {
        String key = PREFIX + "." + configuration.getName();
        if (partitioned(configuration)) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".value-cache is true and " + key + ".scope is 'partitioned' for the loader '"
                    + loader + "'. The ValueCache sees the plain keys of the loader, so it cannot keep the partitions apart. Fix: set "
                    + key + ".scope=global and let the key of the loader hold the tenant, or remove " + key + ".value-cache to use the cache "
                    + "of the library with the partitioned scope.");
        }
        if (configuration.getMaxSize() != null) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".max-size is set for the loader '" + loader + "', and " + key
                    + ".value-cache is true. The ValueCache of the application bounds itself. Fix: remove " + key + ".max-size.");
        }
        if (configuration.getTimeToLive() != null) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".time-to-live is set for the loader '" + loader + "', and " + key
                    + ".value-cache is true. The ValueCache of the application expires its values itself. Fix: remove " + key + ".time-to-live.");
        }
        rejectContext(configuration, loader, contextual, beanType);
        probe(key, loader, customizers, true);
        Optional<ValueCache> cache;
        try {
            cache = beans.findBean(ValueCache.class, Qualifiers.byName(loader));
        } catch (NonUniqueBeanException e) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".value-cache is true, and more than one org.dataloader.ValueCache bean "
                    + "matches the qualifier @Named(\"" + loader + "\") for the loader '" + loader + "'. Fix: keep exactly one of them, or "
                    + "give the others another qualifier.", e);
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".value-cache is true, and the ValueCache bean with the qualifier @Named(\""
                    + loader + "\") for the loader '" + loader + "' cannot be created: " + e.getClass().getSimpleName()
                    + (root == e ? "" : ", caused by " + root) + ". A cache bean that injects GraphQLSharedLoaderCache is a cycle; inject a "
                    + "Provider of it instead. Fix: correct the failure of the bean, which is the cause of this exception, or remove "
                    + key + ".value-cache.", e);
        }
        if (cache.isEmpty()) {
            throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + ".value-cache is true, and the application has no org.dataloader.ValueCache "
                    + "bean with the qualifier @Named(\"" + loader + "\") for the loader '" + loader + "'. Fix: register a @Singleton "
                    + "@Named(\"" + loader + "\") bean that implements ValueCache, or remove " + key + ".value-cache.");
        }
        @SuppressWarnings("unchecked")
        ValueCache<Object, Object> valueCache = cache.get();
        return new ValueCacheSharedLoaderStore<>(loader, valueCache, listeners);
    }

    /**
     * @param configuration an entry
     * @return whether the entry names the partitioned scope
     */
    public static boolean partitioned(SharedDataLoaderConfiguration configuration) {
        return SharedDataLoaderConfiguration.SCOPE_PARTITIONED.equalsIgnoreCase(configuration.getScope());
    }

    /**
     * Applies the customizers to fresh options once; this calls the code of the customizers at startup.
     *
     * @param valueCache whether the entry makes a {@code ValueCache} bean the store, which a {@code ValueCache} of a customizer would contest
     */
    private static void probe(String key, String loader, GraphQLDataLoaderOptionsCustomizer[] customizers, boolean valueCache) {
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
        if (options.valueCache().isPresent()) {
            if (valueCache) {
                throw failure(BindingCode.SHARED_DATA_LOADER_OPTIONS, "The customizers of the shared loader '" + loader + "' set a ValueCache, and "
                        + key + ".value-cache makes the ValueCache bean named '" + loader + "' the store of the shared cache, so two caches "
                        + "would answer for the loader. Fix: remove the ValueCache from the customizer, or remove " + key + ".value-cache.");
            }
            LOG.warn("The customizers of the shared loader '{}' set a ValueCache. It sits behind the shared cache of the library, so each value "
                    + "is cached twice and the invalidation of GraphQLSharedLoaderCache never reaches it. Set {}.value-cache=true to make "
                    + "the ValueCache bean named '{}' the store of the shared cache, or remove the ValueCache from the customizer.",
                    loader, key, loader);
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

    private static ExecutionSetupException failure(BindingCode code, String message, Throwable cause) {
        return new ExecutionSetupException(code, message, cause);
    }

    /** The default entry together with its parsed {@code applies-to} patterns. */
    public static final class DefaultEntry {

        private final SharedDataLoaderConfiguration configuration;
        private final List<String> patterns;
        private final List<String> written;

        /**
         * @param configuration the entry named {@code default}
         * @throws ExecutionSetupException when it has no {@code applies-to}, or a pattern in it is blank
         */
        DefaultEntry(SharedDataLoaderConfiguration configuration) {
            this.configuration = configuration;
            String key = PREFIX + "." + configuration.getName() + ".applies-to";
            List<String> appliesTo = configuration.getAppliesTo();
            if (appliesTo == null || appliesTo.isEmpty()) {
                throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + " is not set. The default entry shares the cache of the "
                        + "loaders it lists, so that nothing is shared by accident. Fix: list the loader names it covers, with * for any "
                        + "run of characters, such as " + key + "=product*,brand, or " + key + "=* for every loader that has no entry "
                        + "of its own; or remove " + PREFIX + "." + configuration.getName() + ".");
            }
            List<String> normalizedPatterns = new ArrayList<>(appliesTo.size());
            for (String pattern : appliesTo) {
                String normalized = pattern == null ? "" : normalized(pattern.strip());
                if (normalized.isEmpty()) {
                    throw failure(BindingCode.SHARED_DATA_LOADER_CONFIG, key + " has an empty pattern. Fix: write a loader name, with * "
                            + "for any run of characters, or remove the pattern.");
                }
                normalizedPatterns.add(normalized);
            }
            this.patterns = List.copyOf(normalizedPatterns);
            this.written = appliesTo.stream().map(String::strip).toList();
        }

        /** @return the default entry */
        public SharedDataLoaderConfiguration configuration() {
            return configuration;
        }

        /**
         * @param loader the name of a loader
         * @return whether a pattern of {@code applies-to} matches it
         */
        public boolean covers(String loader) {
            String name = normalized(loader);
            return patterns.stream().anyMatch(pattern -> glob(pattern, name));
        }

        /**
         * @param loaders the names of all loaders
         * @return the patterns, as written, that match none of them
         */
        public List<String> unmatched(List<String> loaders) {
            List<String> names = loaders.stream().map(SharedLoaders::normalized).toList();
            List<String> none = new ArrayList<>();
            for (int i = 0; i < patterns.size(); i++) {
                String pattern = patterns.get(i);
                if (names.stream().noneMatch(name -> glob(pattern, name))) {
                    none.add(written.get(i));
                }
            }
            return none;
        }

        /** Matches a name against a pattern in which {@code *} stands for any run of characters, the empty one included. */
        private static boolean glob(String pattern, String name) {
            int p = 0;
            int n = 0;
            int star = -1;
            int resume = 0;
            while (n < name.length()) {
                if (p < pattern.length() && pattern.charAt(p) == '*') {
                    star = p++;
                    resume = n;
                } else if (p < pattern.length() && pattern.charAt(p) == name.charAt(n)) {
                    p++;
                    n++;
                } else if (star >= 0) {
                    p = star + 1;
                    n = ++resume;
                } else {
                    return false;
                }
            }
            while (p < pattern.length() && pattern.charAt(p) == '*') {
                p++;
            }
            return p == pattern.length();
        }
    }

}
