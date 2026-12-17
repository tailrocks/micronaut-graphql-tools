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
package io.micronaut.graphql.tools.codegen;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * How a client reads and writes the JSON value of a custom scalar, as the value of the option {@code scalarWireForms} names it. A
 * form applies to the classes that {@link #supportedBy(String)} lists; a scalar mapped to another class has the wire form of
 * Micronaut Serialization for that class.
 */
public enum ScalarWireForm {

    /** A JSON string: the digits of a number, or the ISO-8601 text of a {@code java.time} value. */
    STRING,

    /** A JSON number. */
    NUMBER,

    /** A JSON number when a JavaScript number holds the value exactly (up to 2<sup>53</sup> - 1 in magnitude), a JSON string otherwise. */
    NUMBER_OR_STRING,

    /** A JSON number of the milliseconds since the epoch ({@code Instant}) or of the length ({@code Duration}). */
    EPOCH_MILLIS,

    /** A JSON number of the seconds since the epoch ({@code Instant}) or of the length ({@code Duration}). */
    EPOCH_SECONDS,

    /**
     * A JSON string with an ISO-8601 instant in UTC, {@code yyyy-MM-dd'T'HH:mm:ss[.SSS]'Z'}: the wall clock of a {@code LocalDateTime}
     * taken as UTC, or a {@code java.util.Date}. The text is written with the seconds and the fraction in groups of three digits, and read
     * from an instant, an offset date-time, a local date-time or a date, with an offset converted to UTC. It is the wire of
     * graphql-java-datetime.
     */
    UTC_INSTANT;

    private static final Map<String, Set<ScalarWireForm>> SUPPORTED = Map.ofEntries(
            Map.entry("java.lang.Long", EnumSet.of(STRING, NUMBER, NUMBER_OR_STRING)),
            Map.entry("java.math.BigDecimal", EnumSet.of(STRING, NUMBER)),
            Map.entry("java.math.BigInteger", EnumSet.of(STRING, NUMBER, NUMBER_OR_STRING)),
            Map.entry("java.time.YearMonth", EnumSet.of(STRING)),
            Map.entry("java.time.Year", EnumSet.of(STRING, NUMBER)),
            Map.entry("java.time.Instant", EnumSet.of(STRING, EPOCH_MILLIS, EPOCH_SECONDS)),
            Map.entry("java.time.Duration", EnumSet.of(STRING, EPOCH_MILLIS, EPOCH_SECONDS)),
            Map.entry("java.time.OffsetDateTime", EnumSet.of(STRING)),
            Map.entry("java.time.ZonedDateTime", EnumSet.of(STRING)),
            Map.entry("java.time.LocalDateTime", EnumSet.of(STRING, UTC_INSTANT)),
            Map.entry("java.util.Date", EnumSet.of(UTC_INSTANT)),
            Map.entry("java.time.LocalDate", EnumSet.of(STRING)),
            Map.entry("java.time.LocalTime", EnumSet.of(STRING)),
            Map.entry("java.time.OffsetTime", EnumSet.of(STRING)));

    private static final Map<String, ScalarWireForm> PRESETS = Map.of(
            "java.lang.Long", NUMBER_OR_STRING,
            "java.math.BigDecimal", STRING,
            "java.math.BigInteger", STRING,
            "java.time.YearMonth", STRING);

    /**
     * The forms that a class can be read and written in.
     *
     * @param className the qualified name of the class
     * @return the forms, empty for a class that has none
     */
    public static Set<ScalarWireForm> supportedBy(String className) {
        return SUPPORTED.getOrDefault(className, Set.of());
    }

    /**
     * The form that client mode gives a scalar of a class when {@code scalarWireForms} names none: {@code Long} is
     * {@link #NUMBER_OR_STRING}, so a value that a JavaScript client cannot hold is not rounded; {@code BigDecimal} and
     * {@code BigInteger} are {@link #STRING}, so no digit is lost; {@code YearMonth} is {@link #STRING}, which Micronaut Serialization
     * cannot write on its own.
     *
     * @param className the qualified name of the class
     * @return the form, or {@code null} when the class has no preset
     */
    public static ScalarWireForm presetOf(String className) {
        return PRESETS.get(className);
    }
}
