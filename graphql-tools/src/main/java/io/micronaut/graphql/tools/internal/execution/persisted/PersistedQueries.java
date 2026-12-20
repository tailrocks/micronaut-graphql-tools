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

import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.BeanContext;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.PersistedQueriesConfiguration;
import io.micronaut.graphql.tools.config.PersistedQueryMode;
import io.micronaut.graphql.tools.execution.GraphQLExecutionErrors;
import io.micronaut.graphql.tools.persisted.PersistedQueryStore;
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;

/**
 * The persisted-query rules of one library invocation, for the modes {@code apq} and {@code allow-list}: it turns the
 * {@code extensions.persistedQuery} of a request into the text that runs, or into a request error. The invocation holds
 * one only when the mode is not {@code off}, so a library that does not use persisted queries pays one {@code null} check
 * on the request path and allocates nothing.
 *
 * <p>The extension is parsed once into the lower-case hash, and the store is called with that hash. The hash of a text
 * is computed only when the text arrives with a hash that the store does not know already (a text that equals the stored
 * one was verified when it was stored), and a text is stored only after it matched its hash.</p>
 */
@Internal
public final class PersistedQueries {

    static final String EXTENSION = "persistedQuery";

    private static final int HASH_LENGTH = 64;

    private final PersistedQueryMode mode;
    private final PersistedQueryStore store;
    private final int maxQueryLength;

    PersistedQueries(PersistedQueryMode mode, PersistedQueryStore store, int maxQueryLength) {
        this.mode = mode;
        this.store = store;
        this.maxQueryLength = maxQueryLength;
    }

    /**
     * @param configuration the configuration
     * @param beanContext   the bean context
     * @return the rules for the configured mode, or {@code null} for {@code off}; fails the startup on a store setup that cannot work
     */
    @Nullable
    public static PersistedQueries create(GraphQLToolsConfiguration configuration, BeanContext beanContext) {
        PersistedQueriesConfiguration options = configuration.getPersistedQueries();
        if (options.getMode() == PersistedQueryMode.OFF) {
            return null;
        }
        PersistedQueryStore store = beanContext.getBean(PersistedQueryStore.class);
        if (store instanceof DefaultPersistedQueryStore library) {
            if (options.getMode() == PersistedQueryMode.ALLOW_LIST && library.isEmpty()) {
                throw new ConfigurationException(GraphQLToolsConfiguration.PERSISTED_QUERIES_MODE + " is 'allow-list' and the default store "
                        + "holds no query, so every request would be refused. Set " + GraphQLToolsConfiguration.PERSISTED_QUERIES_LOCATION
                        + " to a JSON file of hash to query, or declare a PersistedQueryStore bean.");
            }
        } else if (options.getLocation() != null) {
            throw new ConfigurationException(GraphQLToolsConfiguration.PERSISTED_QUERIES_LOCATION + " is set, but the application has its own "
                    + "PersistedQueryStore bean (" + store.getClass().getName() + "), which holds its own queries. Remove the key, or load "
                    + "the file in the bean.");
        }
        return new PersistedQueries(options.getMode(), store, options.getMaxQueryLength());
    }

    /**
     * @param data the request
     * @return whether the request is judged here: in {@code allow-list} mode every request is, in {@code apq} mode a request with
     * a {@code persistedQuery} member in its extensions (also a {@code null} one, which is then read as absent)
     */
    public boolean applies(GraphQLInvocationData data) {
        return mode == PersistedQueryMode.ALLOW_LIST
                || data instanceof ExtensionsInvocationData extensions && extensions.getExtensions().containsKey(EXTENSION);
    }

    /**
     * @param data the request, for which {@link #applies} is true
     * @return the text to run, or the request error
     * @throws RuntimeException when the store fails
     */
    public Resolution resolve(GraphQLInvocationData data) {
        Object extension = data instanceof ExtensionsInvocationData extensions ? extensions.getExtensions().get(EXTENSION) : null;
        String text = data.getQuery();
        boolean hasText = text != null && !text.isEmpty();
        if (extension == null) {
            // no extension (allow-list mode only), or "persistedQuery": null, which apq mode reads as absent
            if (mode == PersistedQueryMode.ALLOW_LIST) {
                return Resolution.NOT_ALLOWED;
            }
            return hasText ? new Resolution.Query(text) : Resolution.NOT_SUPPORTED;
        }
        String hash = hashOf(extension);
        if (hash == null) {
            return Resolution.NOT_SUPPORTED;
        }
        String stored = store.find(hash);
        if (mode == PersistedQueryMode.ALLOW_LIST) {
            return stored != null && (!hasText || text.equals(stored)) ? new Resolution.Query(stored) : Resolution.NOT_ALLOWED;
        }
        if (!hasText) {
            return stored != null ? new Resolution.Query(stored) : Resolution.NOT_FOUND;
        }
        if (text.equals(stored)) {
            return new Resolution.Query(text);
        }
        // a text that is not well-formed UTF-16 has no hash, so it is a mismatch and is never stored
        if (!hash.equals(sha256(text))) {
            return Resolution.HASH_MISMATCH;
        }
        if (text.length() <= maxQueryLength) {
            store.put(hash, text);
        }
        return new Resolution.Query(text);
    }

    /**
     * @param extension the value of {@code extensions.persistedQuery}
     * @return the hash in lower case, or null when the extension is not an object with version 1 and 64 hexadecimal digits
     */
    @Nullable
    private static String hashOf(Object extension) {
        if (!(extension instanceof Map<?, ?> map) || !(map.get("version") instanceof Number version) || version.doubleValue() != 1d
                || !(map.get("sha256Hash") instanceof String hash) || hash.length() != HASH_LENGTH) {
            return null;
        }
        boolean lower = true;
        for (int i = 0; i < HASH_LENGTH; i++) {
            char c = hash.charAt(i);
            if (c >= 'A' && c <= 'F') {
                lower = false;
            } else if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f')) {
                return null;
            }
        }
        return lower ? hash : hash.toLowerCase(Locale.ROOT);
    }

    /**
     * @param text the query text
     * @return the SHA-256 of its UTF-8 bytes as 64 lower-case hexadecimal digits, or null when the text is not well-formed UTF-16
     * (an unpaired surrogate): {@code String.getBytes} would write {@code ?} for it, so the text would get the hash of another one
     */
    @Nullable
    static String sha256(String text) {
        ByteBuffer bytes;
        try {
            bytes = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(text));
        } catch (CharacterCodingException e) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }

    /** What a persisted-query request turns into. */
    public sealed interface Resolution {

        Failure NOT_FOUND = new Failure(GraphQLExecutionErrors.PERSISTED_QUERY_NOT_FOUND, "PersistedQueryNotFound");
        Failure NOT_SUPPORTED = new Failure(GraphQLExecutionErrors.PERSISTED_QUERY_NOT_SUPPORTED,
                "PersistedQueryNotSupported");
        Failure HASH_MISMATCH = new Failure(GraphQLExecutionErrors.PERSISTED_QUERY_HASH_MISMATCH,
                "The sha256Hash of the persistedQuery extension is not the hash of the query.");
        Failure NOT_ALLOWED = new Failure(GraphQLExecutionErrors.PERSISTED_QUERY_NOT_ALLOWED,
                "Only persisted queries run: send the sha256Hash of a query that the server knows in extensions.persistedQuery.");

        /**
         * The query to run.
         *
         * @param text the text of the query to run
         */
        record Query(String text) implements Resolution {
        }

        /**
         * A request error.
         *
         * @param code    the {@code extensions.code} of the error
         * @param message the message of the error
         */
        record Failure(String code, String message) implements Resolution {
        }

    }

}
