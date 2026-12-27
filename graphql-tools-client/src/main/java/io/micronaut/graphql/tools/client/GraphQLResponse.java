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

import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.http.HttpResponse;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A GraphQL response.
 *
 * <p>{@code hasData} tells a response with no {@code data} entry (a request that failed before execution) from one with
 * {@code "data": null}: both have a {@code null} {@link #data()}.</p>
 *
 * @param data         the decoded {@code data}, or {@code null} when it is absent or {@code null}
 * @param hasData      whether the response has a {@code data} entry
 * @param errors       the {@code errors} of the response, empty when it has none
 * @param extensions   the {@code extensions} of the response, empty when it has none
 * @param httpResponse the HTTP response that carried it, or {@code null} when it was not decoded from one
 * @param <D>          the type of the {@code data}
 * @since 1.0.0
 */
public record GraphQLResponse<D extends @Nullable Object>(
        @Nullable D data,
        boolean hasData,
        List<GraphQLError> errors,
        Map<String, @Nullable Object> extensions,
        @Nullable HttpResponse<?> httpResponse) {

    /**
     * Copies the collections and replaces an absent value with an empty one.
     *
     * @param data         the decoded {@code data}, or {@code null}
     * @param hasData      whether the response has a {@code data} entry
     * @param errors       the errors, or {@code null} for none
     * @param extensions   the extensions, or {@code null} for none
     * @param httpResponse the HTTP response, or {@code null} for none
     */
    public GraphQLResponse(@Nullable D data, boolean hasData, @Nullable List<GraphQLError> errors,
                           @Nullable Map<String, @Nullable Object> extensions, @Nullable HttpResponse<?> httpResponse) {
        this.data = data;
        this.hasData = hasData;
        this.errors = errors == null || errors.isEmpty() ? List.of() : List.copyOf(errors);
        this.extensions = extensions == null || extensions.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(extensions));
        this.httpResponse = httpResponse;
    }

    /**
     * The {@code data}, as a JavaBean property, so that {@code response.data} reads it in Kotlin and Groovy. Same as {@link #data()}.
     *
     * @return the {@code data}, or {@code null} when it is absent or {@code null}
     */
    public @Nullable D getData() {
        return data;
    }

    /**
     * The {@code errors}, as a JavaBean property, so that {@code response.errors} reads it in Kotlin and Groovy.
     * {@link #errors()} keeps returning a list that is never {@code null}.
     *
     * @return the errors, or {@code null} when the response has none
     */
    public @Nullable List<GraphQLError> getErrors() {
        return errors.isEmpty() ? null : errors;
    }

    /**
     * Returns the response with an HTTP response attached.
     *
     * @param httpResponse the HTTP response, or {@code null} for none
     * @return a copy of this response
     */
    public GraphQLResponse<D> withHttpResponse(@Nullable HttpResponse<?> httpResponse) {
        return new GraphQLResponse<>(data, hasData, errors, extensions, httpResponse);
    }

    /**
     * Returns the {@code data}, or throws when the response has errors or no {@code data} entry. The result is {@code null}
     * only when the server sent {@code "data": null} without errors, or a {@code null} root field that was unwrapped.
     * This is the strict reading: any error throws. For a partial result, which keeps the data that did not fail, use
     * {@link #requireData()}.
     *
     * @return the {@code data}
     * @throws GraphQLErrorsException when the response has errors, even when it has partial data
     * @throws GraphQLClientException when the response has no errors and no {@code data} entry
     */
    public @Nullable D dataOrThrow() {
        if (!errors.isEmpty()) {
            throw new GraphQLErrorsException(errors, this);
        }
        if (!hasData) {
            throw new GraphQLClientException(GraphQLClientException.NO_DATA, "The response has neither data nor errors");
        }
        return data;
    }

    /**
     * Tells whether the response has errors.
     *
     * @return {@code true} when {@link #errors()} is not empty
     * @since 2.0.0
     */
    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    /**
     * Tells whether the response is a partial result: it has {@code data} and errors, because a field that failed is {@code null} and the
     * others were returned.
     *
     * @return {@code true} when {@link #data()} is not {@code null} and {@link #errors()} is not empty
     * @since 2.0.0
     */
    public boolean isPartial() {
        return data != null && !errors.isEmpty();
    }

    /**
     * Returns the {@code data}, which is never {@code null}: the non-null replacement for {@link #data()}. It mirrors a Kotlin
     * {@code data!!} with a typed exception in place of a {@link NullPointerException}. GraphQL allows {@code data} and {@code errors}
     * together, so the data of a partial result is returned, and its failed fields are {@code null} in it; read {@link #errors()} to
     * see them. Use {@link #dataOrThrow()} for the strict reading, which throws on any error.
     *
     * @return the {@code data}, also when the response has errors
     * @throws GraphQLErrorsException when the {@code data} is {@code null} or absent and the response has errors; it carries the response
     * @throws GraphQLClientException with the code {@link GraphQLClientException#NO_DATA} when the {@code data} is {@code null} or absent
     *                                and the response has no errors
     * @since 2.0.0
     */
    public @NonNull D requireData() {
        if (data != null) {
            return data;
        }
        if (!errors.isEmpty()) {
            throw new GraphQLErrorsException(errors, this);
        }
        throw new GraphQLClientException(GraphQLClientException.NO_DATA,
                hasData ? "The response carried no data: the data is null" : "The response carried no data: it has no data entry");
    }

    /**
     * Returns the response as one of three cases, so that a {@code switch} or a {@code when} handles each of them and the data of a
     * success or of a partial result is known not to be {@code null}. It is a view of {@link #data()} and {@link #errors()}, the fields
     * that {@link #hasErrors()}, {@link #isPartial()} and {@link #requireData()} read, so it always agrees with them, and it keeps no state:
     * each call returns a new value.
     *
     * <ul>
     * <li>{@link Outcome.Success}: {@link #data()} is not {@code null} and {@link #hasErrors()} is {@code false}.</li>
     * <li>{@link Outcome.Partial}: {@link #isPartial()}, that is {@link #data()} is not {@code null} and the response has errors.</li>
     * <li>{@link Outcome.Failure}: {@link #data()} is {@code null}, whether the response has {@code "data": null} or no {@code data}
     * entry; {@link #requireData()} throws for exactly these responses. {@link Outcome.Failure#errors()} is the {@link #errors()} of
     * the response, which is empty when the response carries none, for example a response without a body. {@link #hasData()} still
     * tells the two apart.</li>
     * </ul>
     *
     * @return the outcome of this response
     * @since 2.0.0
     */
    public Outcome<D> outcome() {
        if (data == null) {
            return new Outcome.Failure<>(errors);
        }
        return errors.isEmpty() ? new Outcome.Success<>(data) : new Outcome.Partial<>(data, errors);
    }

    /**
     * Tells whether the HTTP response, when there is one, has a 2xx status.
     *
     * @return {@code true} when there is no HTTP response attached or its status is 2xx
     * @since 2.0.0
     */
    public boolean isSuccessStatus() {
        if (httpResponse == null) {
            return true;
        }
        int status = httpResponse.code();
        return status >= 200 && status < 300;
    }

    /**
     * Returns this response when its status is a success, and throws otherwise. It is the check that
     * {@code failOnErrorStatus} makes on every call, for a client that keeps error statuses as values.
     *
     * @return this response, when {@link #isSuccessStatus()}
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException when the status is not 2xx; its {@code getResponse()} is this response
     * @since 2.0.0
     */
    public GraphQLResponse<D> requireSuccessStatus() {
        if (isSuccessStatus()) {
            return this;
        }
        throw GraphQLTransportException.errorStatus("requireSuccessStatus", httpResponse, httpResponse.getBody(byte[].class).orElse(null), this);
    }

    /**
     * Returns the errors that carry a code.
     *
     * @param code the code, as {@link GraphQLError#code()} reads it
     * @return the errors with that code, in order, empty when there is none
     * @since 2.0.0
     */
    public List<GraphQLError> errorsWithCode(String code) {
        Objects.requireNonNull(code, "code");
        return errors.stream().filter(error -> code.equals(error.code())).toList();
    }

    /**
     * What a {@link GraphQLResponse} is: a {@link Success}, a {@link Partial} result or a {@link Failure}. The three cases are
     * exhaustive, so a {@code switch} over an {@code Outcome} needs no default branch. It is not serialized and has no state of its own;
     * {@link GraphQLResponse#outcome()} derives it from the response.
     *
     * @param <D> the type of the {@code data}
     * @since 2.0.0
     */
    public sealed interface Outcome<D extends @Nullable Object> permits Outcome.Success, Outcome.Partial, Outcome.Failure {

        /**
         * A response with {@code data} and no errors.
         *
         * @param data the {@code data}, never {@code null}
         * @param <D>  the type of the {@code data}
         * @since 2.0.0
         */
        record Success<D extends @Nullable Object>(@NonNull D data) implements Outcome<D> {

            /**
             * Rejects a {@code null} data.
             *
             * @param data the {@code data}
             */
            public Success {
                Objects.requireNonNull(data, "data");
            }
        }

        /**
         * A partial result: {@code data} and at least one error, because a field that failed is {@code null} and the others were returned.
         *
         * @param data   the {@code data}, never {@code null}; the failed fields are {@code null} in it
         * @param errors the errors, never empty, an unmodifiable copy
         * @param <D>    the type of the {@code data}
         * @since 2.0.0
         */
        record Partial<D extends @Nullable Object>(@NonNull D data, List<GraphQLError> errors) implements Outcome<D> {

            /**
             * Rejects a {@code null} data and an empty list of errors, and copies the errors.
             *
             * @param data   the {@code data}
             * @param errors the errors
             */
            public Partial {
                Objects.requireNonNull(data, "data");
                errors = List.copyOf(errors);
                if (errors.isEmpty()) {
                    throw new IllegalArgumentException("A partial result has at least one error");
                }
            }
        }

        /**
         * A response without {@code data}: the data is {@code null} or absent.
         *
         * @param errors the errors of the response, an unmodifiable copy; empty when the response carries none, for example a response
         *               without a body
         * @param <D>    the type of the {@code data}
         * @since 2.0.0
         */
        record Failure<D extends @Nullable Object>(List<GraphQLError> errors) implements Outcome<D> {

            /**
             * Copies the errors.
             *
             * @param errors the errors
             */
            public Failure {
                errors = List.copyOf(errors);
            }
        }
    }
}
