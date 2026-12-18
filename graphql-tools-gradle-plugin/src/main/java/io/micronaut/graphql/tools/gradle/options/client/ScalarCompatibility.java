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
 * The wire profile that a client uses for the date and time scalars. The constant names are the values of the generator's enum of the
 * same name, which {@code client { scalarCompatibility = ... }} sets.
 */
public enum ScalarCompatibility {

    /** The wire forms of the generator's presets, and Micronaut Serialization for the other classes. */
    NONE,

    /**
     * The wire of graphql-java-datetime: what a server with {@code micronaut.graphql.tools.scalars.compatibility=graphql-java-datetime}
     * reads and writes. A scalar that has a {@code wireForm} or a {@code codec} keeps it.
     */
    GRAPHQL_JAVA_DATETIME
}
