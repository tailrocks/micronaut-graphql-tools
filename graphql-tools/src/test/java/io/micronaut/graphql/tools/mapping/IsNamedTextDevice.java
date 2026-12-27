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
package io.micronaut.graphql.tools.mapping;

import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

/**
 * A Java property {@code isX} read by {@code getIsX()}, and a method {@code isX()} of the same type that names the same field.
 * The property {@code x} that the introspection would read from {@code isX()} is left out, so {@code isX()} is a method only.
 */
@GraphQLType
@Introspected(excludes = "x")
public final class IsNamedTextDevice {

    /**
     * @return the raw value
     */
    @GraphQLField("isX")
    public String getIsX() {
        return "raw";
    }

    /**
     * @return the value as the field is meant to show it
     */
    @GraphQLField("isX")
    @Deprecated
    public String isX() {
        return "computed";
    }
}
