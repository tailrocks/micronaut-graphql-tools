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

/**
 * The wire profile that a client uses for the date and time scalars, the value of the {@code scalarCompatibility} option. It is the
 * client side of the {@code micronaut.graphql.tools.scalars.compatibility} setting of a server: a client generated with the profile of
 * the server reads and writes the server's text for the scalars that the profile covers.
 */
public enum ScalarCompatibility {
    /** The wire forms of {@link ScalarWireForm#presetOf(String)}, and Micronaut Serialization for the other classes. */
    NONE,
    /**
     * The wire of graphql-java-datetime 6.0.0: a {@code LocalDateTime} is an ISO instant in UTC ({@code 2017-07-09T11:54:42Z}) and is
     * read from an instant, an offset date-time, a local date-time or a date; a {@code LocalDate}, {@code LocalTime},
     * {@code OffsetDateTime}, {@code YearMonth} and {@code Duration} are ISO strings. A scalar with an entry in
     * {@code scalarWireForms} or {@code scalarCodecs} keeps it.
     */
    GRAPHQL_JAVA_DATETIME
}
