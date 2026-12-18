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
package io.micronaut.graphql.tools.gradle.options.client;

/**
 * How a client reads and writes the JSON value of a custom scalar. The constant names are the values of the generator's enum of the
 * same name, which {@code scalars { register("Name") { wireForm = ... } }} sets.
 */
public enum ScalarWireForm {

    /** A JSON string: the digits of a number, or the ISO-8601 text of a {@code java.time} value. */
    STRING,

    /** A JSON number. */
    NUMBER,

    /** A JSON number when a JavaScript number holds the value exactly, a JSON string otherwise. */
    NUMBER_OR_STRING,

    /** A JSON number of the milliseconds since the epoch ({@code Instant}) or of the length ({@code Duration}). */
    EPOCH_MILLIS,

    /** A JSON number of the seconds since the epoch ({@code Instant}) or of the length ({@code Duration}). */
    EPOCH_SECONDS,

    /**
     * A JSON string with an ISO-8601 instant in UTC, as graphql-java-datetime writes it: the wall clock of a {@code LocalDateTime}
     * taken as UTC, or a {@code java.util.Date}. It is read from an instant, an offset date-time, a local date-time or a date.
     */
    UTC_INSTANT
}
