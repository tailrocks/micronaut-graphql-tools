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
package io.micronaut.graphql.tools.config;

/**
 * How the depth and complexity limits, and the protection listeners, count a named fragment that an operation spreads more than once, as the value of
 * {@code micronaut.graphql.tools.protection.count-fragments}.
 *
 * @since 1.0.0
 */
public enum FragmentCounting {

    /**
     * A fragment definition counts once in an operation, at its first spread, as graphql-java counts it: a later spread adds
     * no depth and no complexity.
     */
    DEDUPLICATED,

    /**
     * Every spread counts where it stands, so the numbers are those of the operation with each spread replaced by the fields
     * of its fragment. The default.
     */
    EXPANDED

}
