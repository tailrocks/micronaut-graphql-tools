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
package io.micronaut.graphql.tools.input;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The value of a nullable GraphQL argument or input object field that tells an omitted value from an explicit
 * {@code null}. Declare a resolver parameter or an input class property as {@code ArgumentValue<T>} instead of
 * {@code T}; declaring it is all it takes.
 * <ul>
 *     <li>{@link #isOmitted()}: the client did not provide the value, and the schema declares no default for it;</li>
 *     <li>{@link #isNull()}: the client provided an explicit {@code null};</li>
 *     <li>{@link #isPresent()}: the client provided a value or an explicit {@code null}, or the schema's default applies;</li>
 *     <li>{@link #hasValue()}: as {@code isPresent()}, but not for {@code null}.</li>
 * </ul>
 *
 * @param <T> the Java type of the value
 * @since 1.0.0
 */
public final class ArgumentValue<T extends @Nullable Object> {

    private static final ArgumentValue<?> OMITTED = new ArgumentValue<>(true, null);
    private static final ArgumentValue<?> NULL = new ArgumentValue<>(false, null);

    private final boolean omitted;
    private final @Nullable T value;

    private ArgumentValue(boolean omitted, @Nullable T value) {
        this.omitted = omitted;
        this.value = value;
    }

    @SuppressWarnings("unchecked")
    public static <T extends @Nullable Object> ArgumentValue<T> omitted() {
        return (ArgumentValue<T>) OMITTED;
    }

    /**
     * @param value the value the client provided, {@code null} for an explicit {@code null}
     * @param <T>   the Java type of the value
     * @return a provided value
     */
    @SuppressWarnings("unchecked")
    public static <T extends @Nullable Object> ArgumentValue<T> ofNullable(@Nullable T value) {
        return value == null ? (ArgumentValue<T>) NULL : new ArgumentValue<>(false, value);
    }

    public boolean isOmitted() {
        return omitted;
    }

    public boolean isNull() {
        return !omitted && value == null;
    }

    /**
     * @return whether a value other than {@code null} is provided, by the client or by the schema's default
     * @since 1.0.0
     */
    public boolean hasValue() {
        return value != null;
    }

    /**
     * @return whether the value is provided, an explicit {@code null} included; the opposite of {@link #isOmitted()}. Use
     * {@link #hasValue()} for a value that is not {@code null}. In 1.x this method was {@code false} for an explicit {@code null}.
     */
    public boolean isPresent() {
        return !omitted;
    }

    public @Nullable T getValue() {
        return value;
    }

    /**
     * @return the provided value
     * @throws NoSuchElementException if the value is omitted or an explicit {@code null}
     */
    public @NonNull T getRequired() {
        if (value == null) {
            throw new NoSuchElementException(omitted ? "The value is omitted" : "The value is null");
        }
        return value;
    }

    /**
     * @param other the value to return when this one is omitted
     * @return {@code other} if the value is omitted, and otherwise the value, which is {@code null} for an explicit {@code null}
     */
    public @Nullable T orElse(@Nullable T other) {
        return omitted ? other : value;
    }

    /**
     * @return the provided value, or an empty optional if the value is omitted or an explicit {@code null}: this method goes on
     * ignoring {@code null}, although {@link #isPresent()} is {@code true} for it
     */
    public Optional<@NonNull T> asOptional() {
        return Optional.ofNullable(value);
    }

    /**
     * Runs the action only for a provided, non-null value; an omitted value and an explicit {@code null} are skipped. This method
     * goes on ignoring {@code null}, although {@link #isPresent()} is {@code true} for an explicit {@code null}.
     *
     * @param action the action to run with the provided value
     */
    public void ifPresent(Consumer<? super @NonNull T> action) {
        if (value != null) {
            action.accept(value);
        }
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ArgumentValue<?> that)) {
            return false;
        }
        return omitted == that.omitted && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(omitted, value);
    }

    @Override
    public String toString() {
        if (omitted) {
            return "ArgumentValue.omitted";
        }
        return "ArgumentValue[" + value + "]";
    }

}
