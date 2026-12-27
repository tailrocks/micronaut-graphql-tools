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
package io.micronaut.graphql.tools.client;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * An entry of the {@code errors} list of a GraphQL response.
 *
 * @param message    the message of the error, empty when the response has none
 * @param locations  the places in the document that the error is about, empty when the response has none
 * @param path       the response path of the failed field: field names ({@link String}) and list indexes ({@link Integer}),
 *                   empty when the response has none; a {@code null} that the server sends is kept
 * @param extensions the extensions of the error, empty when the response has none
 * @since 1.0.0
 */
public record GraphQLError(String message, List<Location> locations, List<@Nullable Object> path,
                           Map<String, @Nullable Object> extensions) {

    /**
     * Copies the collections and replaces an absent value with an empty one.
     *
     * @param message    the message, or {@code null} for an empty one
     * @param locations  the locations, or {@code null} for none
     * @param path       the response path, or {@code null} for none
     * @param extensions the extensions, or {@code null} for none
     */
    public GraphQLError(@Nullable String message, @Nullable List<Location> locations, @Nullable List<@Nullable Object> path,
                        @Nullable Map<String, @Nullable Object> extensions) {
        this.message = message == null ? "" : message;
        this.locations = locations == null ? List.of() : List.copyOf(locations);
        this.path = path == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(path));
        this.extensions = extensions == null || extensions.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(extensions));
    }

    /**
     * Returns {@link #message()} as a JavaBean property.
     *
     * @return the message, empty when the response has none
     */
    public String getMessage() {
        return message();
    }

    /**
     * Returns {@link #locations()} as a JavaBean property.
     *
     * @return the locations, empty when the response has none
     */
    public List<Location> getLocations() {
        return locations();
    }

    /**
     * Returns {@link #path()} as a JavaBean property.
     *
     * @return the response path, empty when the response has none
     */
    public List<@Nullable Object> getPath() {
        return path();
    }

    /**
     * Returns {@link #extensions()} as a JavaBean property.
     *
     * @return the extensions, empty when the response has none
     */
    public Map<String, @Nullable Object> getExtensions() {
        return extensions();
    }

    /**
     * Returns the {@code code} of the {@linkplain #extensions() extensions}. It is a convention of servers, not of the GraphQL
     * specification, and it is not a record component, so it is never written as a property.
     *
     * @return the {@code code} extension when it is a {@link String}, {@code null} when it is absent or has another type
     * @since 2.0.0
     */
    public @Nullable String code() {
        return extensions.get("code") instanceof String code ? code : null;
    }

    /**
     * Returns an entry of the {@linkplain #extensions() extensions} when it has the given type.
     *
     * @param key  the name of the extension
     * @param type the class of the value; a primitive class never matches, use its wrapper
     * @param <T>  the type of the value
     * @return the value, empty when the extension is absent or is not an instance of {@code type}
     * @since 2.0.0
     */
    public <T> Optional<T> extension(String key, Class<T> type) {
        Object value = extensions.get(key);
        return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
    }

    /**
     * Creates an error that has a message only.
     *
     * @param message the message
     * @return the error
     */
    public static GraphQLError of(@Nullable String message) {
        return new GraphQLError(message, null, null, null);
    }

    /**
     * A place in a GraphQL document.
     *
     * @param line   the line, starting at 1
     * @param column the column, starting at 1
     * @since 1.0.0
     */
    public record Location(int line, int column) {

        /**
         * Returns {@link #line()} as a JavaBean property.
         *
         * @return the line, starting at 1
         */
        public int getLine() {
            return line();
        }

        /**
         * Returns {@link #column()} as a JavaBean property.
         *
         * @return the column, starting at 1
         */
        public int getColumn() {
            return column();
        }
    }
}
