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

import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.annotation.Nullable;

import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The value of a nullable operation variable or input object field that tells a left-out value from an explicit {@code null}.
 * A caller chooses per request between three states:
 * <ul>
 *     <li>{@link #omitted()}: the key is not sent, so the server applies the default value that its schema declares, if any;</li>
 *     <li>{@link #nullValue()}: the key is sent with the JSON value {@code null}, which the server does not replace with a default;</li>
 *     <li>{@link #of(Object)}: the key is sent with the encoded value.</li>
 * </ul>
 * Use it as the declared type of a parameter of a declarative operation method, as a component of the variables record and of the
 * input records that the code generator writes, as a property of an input class of your own, or as the value of
 * {@link GraphQLRequest.Builder#variable(String, Object)}. The encoder leaves the key out for an omitted value at each of those
 * places, at any depth and in a list of input objects. It also leaves out the entry of a map whose value is omitted, when the map is
 * a variable of a declarative method or of a {@link GraphQLRequest}, inside a map or a collection of one, or held by an
 * {@code InputValue}. A map that is a property of a class, such as a required variable of a generated operation, a required
 * property of a generated input or a property of a class of your own, is written by Micronaut Serialization, which writes such an
 * entry as {@code null}. A required position (a non-null type without a default value) is declared with its own
 * type and cannot be omitted. An omitted value that has no key to leave out, such as the element of a list, is written as
 * {@code null}.
 *
 * <p>When Micronaut Serialization reads a generated input or variables record, a missing property becomes {@link #omitted()}, an
 * explicit JSON {@code null} becomes {@link #nullValue()}, and a non-null value becomes {@link #of(Object)}. A generated record does this
 * in its constructor, because Micronaut Serialization passes {@code null} for a missing record component. An input record of your own
 * that Micronaut Serialization reads gets {@code null} for a missing {@code InputValue} component unless its constructor replaces it
 * with {@link #omitted()} the same way.
 *
 * <p>The type is the client's counterpart of the {@code ArgumentValue} that a server resolver or input class declares; it is a separate
 * type because the client does not depend on the server runtime.</p>
 *
 * @param <T> the type of the value
 * @since 1.0.0
 */
public final class InputValue<T> {

    private static final InputValue<?> OMITTED = new InputValue<>(true, null);
    private static final InputValue<?> NULL = new InputValue<>(false, null);

    private final boolean omitted;
    private final T value;

    private InputValue(boolean omitted, @Nullable T value) {
        this.omitted = omitted;
        this.value = value;
    }

    /**
     * @param <T> the type of the value
     * @return the value that is left out of the request
     */
    @SuppressWarnings("unchecked")
    @NonNull
    public static <T> InputValue<T> omitted() {
        return (InputValue<T>) OMITTED;
    }

    /**
     * @param <T> the type of the value
     * @return the value that is sent as an explicit JSON {@code null}
     */
    @SuppressWarnings("unchecked")
    @NonNull
    public static <T> InputValue<T> nullValue() {
        return (InputValue<T>) NULL;
    }

    /**
     * @param value the value to send, not {@code null}; use {@link #nullValue()} to send {@code null}
     * @param <T>   the type of the value
     * @return a value that is sent
     * @throws NullPointerException if the value is {@code null}
     */
    @NonNull
    public static <T> InputValue<T> of(@NonNull T value) {
        return new InputValue<>(false, Objects.requireNonNull(value, "value; use InputValue.nullValue() to send null"));
    }

    /**
     * @param value the value to send, or {@code null} for an explicit JSON {@code null}
     * @param <T>   the type of the value
     * @return a value that is sent, or {@link #nullValue()} for {@code null}
     */
    @NonNull
    public static <T> InputValue<T> ofNullable(@Nullable T value) {
        return value == null ? nullValue() : new InputValue<>(false, value);
    }

    /**
     * @param value the value to send, or {@code null} to leave the key out of the request
     * @param <T>   the type of the value
     * @return a value that is sent, or {@link #omitted()} for {@code null}; the counterpart of {@link #ofNullable(Object)}, which sends
     * an explicit null for {@code null}
     */
    @NonNull
    public static <T> InputValue<T> presentIfNotNull(@Nullable T value) {
        return value == null ? omitted() : new InputValue<>(false, value);
    }

    /**
     * @return whether the value is left out of the request
     */
    public boolean isOmitted() {
        return omitted;
    }

    /**
     * @return whether the value is sent as an explicit JSON {@code null}
     */
    public boolean isNull() {
        return !omitted && value == null;
    }

    /**
     * @return whether the value is sent and is not {@code null}
     * @since 1.0.0
     */
    public boolean hasValue() {
        return value != null;
    }

    /**
     * @return whether the value is sent, an explicit {@code null} included; the opposite of {@link #isOmitted()}. Use
     * {@link #hasValue()} for a value that is not {@code null}. In 1.x this method was {@code false} for an explicit {@code null}.
     */
    public boolean isPresent() {
        return !omitted;
    }

    /**
     * @return the value, {@code null} when it is omitted or an explicit {@code null}
     */
    @Nullable
    public T getValue() {
        return value;
    }

    /**
     * @return the value
     * @throws NoSuchElementException if the value is omitted or an explicit {@code null}
     */
    @NonNull
    public T getRequired() {
        if (value == null) {
            throw new NoSuchElementException(omitted ? "The value is omitted" : "The value is null");
        }
        return value;
    }

    /**
     * @param other the value to return when this one is omitted
     * @return {@code other} if the value is omitted, and otherwise the value, which is {@code null} for an explicit {@code null}
     */
    @Nullable
    public T orElse(@Nullable T other) {
        return omitted ? other : value;
    }

    /**
     * @return the value, or an empty optional if the value is omitted or an explicit {@code null}: this method goes on ignoring
     * {@code null}, although {@link #isPresent()} is {@code true} for it
     */
    @NonNull
    public Optional<T> asOptional() {
        return Optional.ofNullable(value);
    }

    /**
     * Runs the action only for a value that is sent and is not {@code null}; an omitted value and an explicit {@code null} are skipped.
     * This method goes on ignoring {@code null}, although {@link #isPresent()} is {@code true} for an explicit {@code null}.
     *
     * @param action the action to run with the value
     */
    public void ifPresent(@NonNull Consumer<? super T> action) {
        if (value != null) {
            action.accept(value);
        }
    }

    /**
     * Changes the value that is sent. An omitted value stays omitted and an explicit {@code null} stays {@code null}, and the function
     * is not called for either: this method goes on ignoring {@code null}, although {@link #isPresent()} is {@code true} for it. A
     * function that returns {@code null} gives an explicit {@code null}.
     *
     * @param mapper the function that changes the value
     * @param <R>    the type of the result
     * @return the changed value, {@link #omitted()} or {@link #nullValue()}
     */
    @NonNull
    public <R> InputValue<R> map(@NonNull Function<? super T, ? extends R> mapper) {
        return value == null ? (omitted ? omitted() : nullValue()) : ofNullable(mapper.apply(value));
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof InputValue<?> that && omitted == that.omitted && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(omitted, value);
    }

    @Override
    public String toString() {
        return omitted ? "InputValue.omitted" : value == null ? "InputValue.null" : "InputValue[" + value + "]";
    }
}
