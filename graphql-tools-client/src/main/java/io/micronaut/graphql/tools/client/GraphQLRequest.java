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

import io.micronaut.core.type.Argument;
import io.micronaut.http.HttpMethod;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A GraphQL request: a document with its operation name, variables and extensions, and the type that the {@code data} of the
 * response is decoded to. A request is immutable; build one with {@link #builder(Argument)}.
 *
 * @param <D> the type of the {@code data} of the response
 * @since 1.0.0
 */
public final class GraphQLRequest<D extends @Nullable Object> {

    private static final Argument<Map<String, @Nullable Object>> DYNAMIC = Argument.mapOf(String.class, Object.class);

    private final String document;
    private final @Nullable String operationName;
    private final OperationType operationType;
    private final HttpMethod httpMethod;
    private final Map<String, @Nullable Object> variables;
    private final Map<String, @Nullable Object> extensions;
    private final Argument<D> dataType;
    private final @Nullable Duration timeout;

    private GraphQLRequest(Builder<D> builder) {
        this.document = builder.document;
        this.operationName = builder.operationName;
        this.operationType = builder.operationType;
        this.httpMethod = builder.httpMethod;
        this.variables = copy(builder.variables);
        this.extensions = copy(builder.extensions);
        this.dataType = builder.dataType;
        this.timeout = builder.timeout;
    }

    /**
     * Starts a request whose {@code data} is decoded to a map.
     *
     * @return the builder
     */
    public static Builder<Map<String, @Nullable Object>> builder() {
        return new Builder<>(DYNAMIC);
    }

    /**
     * Starts a request whose {@code data} is decoded to a type.
     *
     * @param dataType the type of the {@code data}
     * @param <D>      the type of the {@code data}
     * @return the builder
     */
    public static <D extends @Nullable Object> Builder<D> builder(Class<D> dataType) {
        return new Builder<>(Argument.of(dataType));
    }

    /**
     * Starts a request whose {@code data} is decoded to a type, which may be generic.
     *
     * @param dataType the type of the {@code data}
     * @param <D>      the type of the {@code data}
     * @return the builder
     */
    public static <D extends @Nullable Object> Builder<D> builder(Argument<D> dataType) {
        return new Builder<>(dataType);
    }

    /**
     * Returns the GraphQL document.
     *
     * @return the document, never blank
     */
    public String getDocument() {
        return document;
    }

    /**
     * Returns the name of the operation to run.
     *
     * @return the operation name, or {@code null} when the document has one anonymous operation
     */
    public @Nullable String getOperationName() {
        return operationName;
    }

    /**
     * Returns the kind of the operation.
     *
     * @return the operation type, {@link OperationType#QUERY} unless the builder says otherwise
     */
    public OperationType getOperationType() {
        return operationType;
    }

    /**
     * Returns the HTTP method that sends the request.
     *
     * @return {@link HttpMethod#POST} unless the builder says otherwise; {@link HttpMethod#GET} only for a query
     */
    public HttpMethod getHttpMethod() {
        return httpMethod;
    }

    /**
     * Returns the variables of the operation.
     *
     * @return an unmodifiable map, empty when the request has no variables
     */
    public Map<String, @Nullable Object> getVariables() {
        return variables;
    }

    /**
     * Returns the extensions of the request.
     *
     * @return an unmodifiable map, empty when the request has no extensions
     */
    public Map<String, @Nullable Object> getExtensions() {
        return extensions;
    }

    /**
     * Returns the type that the {@code data} of the response is decoded to.
     *
     * @return the type; a map when the builder was given none
     */
    public Argument<D> getDataType() {
        return dataType;
    }

    /**
     * Returns the deadline of the call.
     *
     * @return the longest time that the call may take, from the moment it is sent; {@code null} when the request sets none, and the
     * settings of the transport alone bound the call
     * @since 2.0.0
     */
    public @Nullable Duration getTimeout() {
        return timeout;
    }

    private static Map<String, @Nullable Object> copy(Map<String, @Nullable Object> source) {
        return source.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    /**
     * The builder of a {@link GraphQLRequest}.
     *
     * @param <D> the type of the {@code data} of the response
     * @since 1.0.0
     */
    public static final class Builder<D extends @Nullable Object> {

        private final Argument<D> dataType;
        private final Map<String, @Nullable Object> variables = new LinkedHashMap<>();
        private final Map<String, @Nullable Object> extensions = new LinkedHashMap<>();
        private @Nullable String document;
        private @Nullable String operationName;
        private OperationType operationType = OperationType.QUERY;
        private HttpMethod httpMethod = HttpMethod.POST;
        private @Nullable Duration timeout;

        private Builder(Argument<D> dataType) {
            this.dataType = Objects.requireNonNull(dataType, "dataType");
        }

        /**
         * Sets the GraphQL document.
         *
         * @param document the document
         * @return this builder
         */
        public Builder<D> document(String document) {
            this.document = document;
            return this;
        }

        /**
         * Sets the name of the operation to run.
         *
         * @param operationName the operation name, or {@code null} for none
         * @return this builder
         */
        public Builder<D> operationName(@Nullable String operationName) {
            this.operationName = operationName;
            return this;
        }

        /**
         * Sets the kind of the operation. The default is {@link OperationType#QUERY}.
         *
         * @param operationType the operation type
         * @return this builder
         */
        public Builder<D> operationType(OperationType operationType) {
            this.operationType = Objects.requireNonNull(operationType, "operationType");
            return this;
        }

        /**
         * Sets the HTTP method that sends the request. The default is {@link HttpMethod#POST}; {@link HttpMethod#GET} sends the
         * parameters in the URL and is allowed for a query only.
         *
         * @param httpMethod {@link HttpMethod#POST} or {@link HttpMethod#GET}
         * @return this builder
         * @throws IllegalArgumentException for any other method
         */
        public Builder<D> httpMethod(HttpMethod httpMethod) {
            if (httpMethod != HttpMethod.POST && httpMethod != HttpMethod.GET) {
                throw new IllegalArgumentException("A GraphQL request is sent with POST or GET, not " + httpMethod);
            }
            this.httpMethod = httpMethod;
            return this;
        }

        /**
         * Sets one variable, replacing a variable of the same name. A {@code null} value is sent as JSON {@code null}, and an
         * {@link InputValue#omitted() omitted} {@link InputValue} removes the variable, so that the request does not send it.
         *
         * @param name  the variable name
         * @param value the value
         * @return this builder
         */
        public Builder<D> variable(String name, @Nullable Object value) {
            Objects.requireNonNull(name, "name");
            if (value instanceof InputValue<?> input && input.isOmitted()) {
                variables.remove(name);
            } else {
                variables.put(name, value);
            }
            return this;
        }

        /**
         * Adds the variables of a map, each as {@link #variable(String, Object)} sets it.
         *
         * @param variables the variables
         * @return this builder
         */
        public Builder<D> variables(Map<String, ?> variables) {
            variables.forEach(this::variable);
            return this;
        }

        /**
         * Sets one extension, replacing an extension of the same name.
         *
         * @param name  the extension name
         * @param value the value
         * @return this builder
         */
        public Builder<D> extension(String name, @Nullable Object value) {
            extensions.put(Objects.requireNonNull(name, "name"), value);
            return this;
        }

        /**
         * Adds the extensions of a map.
         *
         * @param extensions the extensions
         * @return this builder
         */
        public Builder<D> extensions(Map<String, ?> extensions) {
            this.extensions.putAll(extensions);
            return this;
        }

        /**
         * Sets the deadline of the call: the longest time that it may take, from the moment it is sent to the moment the response is
         * complete. When the deadline passes, the call fails with a
         * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException} whose
         * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException#isTimeout() isTimeout()} is {@code true}, and the HTTP
         * exchange is cancelled. The deadline is independent of the timeouts of the transport and can only shorten them: a transport whose
         * read timeout is shorter still ends the call at its own limit. A subscription has no deadline, and
         * {@link GraphQLWebSocketClient} rejects a request that sets one. The default is no deadline.
         *
         * @param timeout the deadline, which must be positive, or {@code null} for none
         * @return this builder
         * @throws IllegalArgumentException when the timeout is zero or negative
         * @since 2.0.0
         */
        public Builder<D> timeout(@Nullable Duration timeout) {
            if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
                throw new IllegalArgumentException("The timeout of a request must be positive, not " + timeout);
            }
            this.timeout = timeout;
            return this;
        }

        /**
         * Builds the request.
         *
         * @return the request
         * @throws IllegalStateException when the document is missing or blank, or the method is GET and the operation is not a query
         */
        public GraphQLRequest<D> build() {
            if (document == null || document.isBlank()) {
                throw new IllegalStateException("A GraphQL request needs a document");
            }
            if (httpMethod == HttpMethod.GET && operationType != OperationType.QUERY) {
                throw new IllegalStateException("Only a query can be sent with GET, not a " + operationType);
            }
            return new GraphQLRequest<>(this);
        }
    }
}
