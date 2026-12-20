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
package io.micronaut.graphql.tools.internal.execution.persisted;

import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.context.annotation.Secondary;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.io.ResourceResolver;
import io.micronaut.core.util.clhm.ConcurrentLinkedHashMap;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.PersistedQueriesConfiguration;
import io.micronaut.graphql.tools.execution.PersistedQueryStore;
import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The library's {@link PersistedQueryStore}: the queries of the configured file, which stay for good, and a bounded
 * least-recently-used map of the queries that clients registered, the structure of the parsed-document cache, bounded by the
 * number of entries and by the characters of their texts added up. It is a
 * {@code @Secondary} bean, so a {@code PersistedQueryStore} bean of the application replaces it. It is created only when a
 * persisted-query mode asks for the store.
 */
@Internal
@Singleton
@Secondary
final class DefaultPersistedQueryStore implements PersistedQueryStore {

    private static final String KEY = GraphQLToolsConfiguration.PERSISTED_QUERIES_LOCATION;

    private final Map<String, String> fixed;
    private final ConcurrentLinkedHashMap<String, String> learned;
    private final int storeSize;

    DefaultPersistedQueryStore(GraphQLToolsConfiguration configuration, ResourceResolver resources, GraphQLJsonSerializer json) {
        PersistedQueriesConfiguration options = configuration.getPersistedQueries();
        this.fixed = options.getLocation() == null ? Map.of() : load(options.getLocation(), resources, json);
        if (options.getMaxQueryLength() > options.getStoreMaxCharacters()) {
            throw new ConfigurationException(GraphQLToolsConfiguration.PERSISTED_QUERIES_MAX_QUERY_LENGTH + " (" + options.getMaxQueryLength()
                    + ") is more than " + GraphQLToolsConfiguration.PERSISTED_QUERIES_STORE_MAX_CHARACTERS + " (" + options.getStoreMaxCharacters()
                    + "), so a query of the longest length could never be kept.");
        }
        this.storeSize = options.getStoreSize();
        // the weight of an entry is the length of its text, so the capacity is the budget of characters; the count is trimmed in put
        this.learned = new ConcurrentLinkedHashMap.Builder<String, String>()
                .maximumWeightedCapacity(options.getStoreMaxCharacters())
                .weigher((String query) -> Math.max(1, query.length()))
                .build();
    }

    @Override
    @Nullable
    public String find(String hash) {
        String query = fixed.get(hash);
        return query != null ? query : learned.get(hash);
    }

    @Override
    public void put(String hash, String query) {
        if (!fixed.containsKey(hash)) {
            learned.put(hash, query);
            // the map bounds the characters; the number of entries is bounded here, by dropping the least recently used
            while (learned.size() > storeSize) {
                Set<String> coldest = learned.ascendingKeySetWithLimit(1);
                if (coldest.isEmpty()) {
                    break;
                }
                learned.remove(coldest.iterator().next());
            }
        }
    }

    boolean isEmpty() {
        return fixed.isEmpty() && learned.isEmpty();
    }

    private static Map<String, String> load(String location, ResourceResolver resources, GraphQLJsonSerializer json) {
        if (!location.startsWith("classpath:") && !location.startsWith("file:")) {
            throw new ConfigurationException(KEY + " is '" + location + "', which must start with 'classpath:' or 'file:'.");
        }
        String text;
        try (InputStream stream = resources.getResourceAsStream(location).orElseThrow(
                () -> new ConfigurationException(KEY + " is '" + location + "', which names no readable resource."))) {
            text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ConfigurationException(KEY + " is '" + location + "', which could not be read: " + e.getMessage(), e);
        }
        Map<?, ?> parsed;
        try {
            parsed = json.deserialize(text, Map.class);
        } catch (RuntimeException e) {
            throw new ConfigurationException(KEY + " is '" + location + "', which is not a JSON object of hash to query: " + e.getMessage(), e);
        }
        if (parsed == null) {
            throw new ConfigurationException(KEY + " is '" + location + "', which is not a JSON object of hash to query.");
        }
        Map<String, String> queries = new HashMap<>();
        parsed.forEach((key, value) -> {
            String hash = key instanceof String name && isHash(name) ? name.toLowerCase(Locale.ROOT) : null;
            if (hash == null) {
                throw new ConfigurationException(KEY + " is '" + location + "', whose key '" + key + "' is not a SHA-256 hash of 64 hexadecimal digits.");
            }
            if (!(value instanceof String query) || query.isBlank()) {
                throw new ConfigurationException(KEY + " is '" + location + "', whose entry '" + key + "' is not the text of a query.");
            }
            if (queries.put(hash, query) != null) {
                throw new ConfigurationException(KEY + " is '" + location + "', which has the hash '" + hash + "' twice, in different letter case.");
            }
        });
        return Map.copyOf(queries);
    }

    private static boolean isHash(String text) {
        if (text.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = text.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f') && !(c >= 'A' && c <= 'F')) {
                return false;
            }
        }
        return true;
    }

}
