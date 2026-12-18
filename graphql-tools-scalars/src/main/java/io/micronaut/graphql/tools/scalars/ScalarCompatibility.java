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
package io.micronaut.graphql.tools.scalars;

/**
 * The wire profile of the date and time scalars, the value of {@code micronaut.graphql.tools.scalars.compatibility}. A profile other
 * than {@link #NONE} gives the scalars that the profile's library has the wire format of that library, byte for byte; the other
 * scalars of the module are not affected. A scalar can leave the profile with {@code micronaut.graphql.tools.scalars.<id>.format}.
 *
 * @since 1.0.0
 */
public enum ScalarCompatibility {

    /** The formats of this module: ISO-8601, strict on read. This is the default. */
    NONE,

    /**
     * The wire of graphql-java-datetime 6.0.0 for {@code LocalDate}, {@code LocalDateTime}, {@code LocalTime},
     * {@code OffsetDateTime}, {@code YearMonth} and {@code Duration}: the same text on write, and the same lenient read.
     */
    GRAPHQL_JAVA_DATETIME
}
