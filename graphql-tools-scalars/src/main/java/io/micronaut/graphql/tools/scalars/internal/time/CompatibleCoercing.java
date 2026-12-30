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
package io.micronaut.graphql.tools.scalars.internal.time;

import graphql.execution.CoercedVariables;
import graphql.language.StringValue;
import graphql.language.Value;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.scalars.internal.WireCoercing;

import java.util.function.Function;

/**
 * A scalar of the graphql-java-datetime wire. It writes a value of its class, and also a string that reads as one; it reads a string
 * with a parser that accepts what graphql-java-datetime accepts, and a value of its class as it is. A literal must be a string. It
 * differs from {@link TextCoercing} in what it accepts, not in how it reports a failure.
 *
 * @param <T> the type the scalar parses to
 */
@Internal
final class CompatibleCoercing<T> extends WireCoercing<T, String> {

    private final Class<T> type;
    private final Function<String, T> parser;
    private final Function<T, String> writer;
    private final String expected;

    /**
     * @param scalarName the name of the scalar
     * @param type       the Java class
     * @param parser     reads a text, and gives {@code null} for a text that is not valid
     * @param writer     writes a value
     * @param expected   what the text looks like, for the message
     */
    CompatibleCoercing(String scalarName, Class<T> type, Function<String, T> parser, Function<T, String> writer, String expected) {
        super(scalarName);
        this.type = type;
        this.parser = parser;
        this.writer = writer;
        this.expected = expected;
    }

    @Override
    protected String write(Object value) {
        T typed = typed(value);
        if (typed == null) {
            throw new IllegalArgumentException("cannot write " + describeOutput(value) + ", expected a value to write as " + expected);
        }
        return writer.apply(typed);
    }

    @Override
    protected T read(Object input) {
        T typed = typed(input);
        if (typed == null) {
            throw invalid(input);
        }
        return typed;
    }

    @Override
    protected T readLiteral(Value<?> literal, CoercedVariables variables) {
        if (!(literal instanceof StringValue)) {
            throw new IllegalArgumentException("expected a string " + expected + ", but was " + describeLiteral(literal));
        }
        String text = ((StringValue) literal).getValue();
        T parsed = parser.apply(text);
        if (parsed == null) {
            throw invalid(text);
        }
        return parsed;
    }

    @Nullable
    private T typed(Object value) {
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        return value instanceof String ? parser.apply((String) value) : null;
    }

    private IllegalArgumentException invalid(Object value) {
        return new IllegalArgumentException(value instanceof String ? "'" + value + "' is not valid, expected " + expected
                : "expected a string " + expected + ", but was " + describe(value));
    }

}
