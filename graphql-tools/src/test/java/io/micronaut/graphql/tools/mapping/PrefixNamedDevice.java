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
 * A Java property {@code iOSVersion} that names its field itself and is read by {@code getiOSVersion()}, and a method
 * {@code getIOSVersion()} that names the same field. Only {@code iOSVersion} is a property, so {@code getIOSVersion()} is a method only.
 */
@GraphQLType
@Introspected(includes = "iOSVersion")
public final class PrefixNamedDevice {

    @GraphQLField("iOSVersion")
    private final String iOSVersion = "raw";

    /**
     * @return the raw value
     */
    public String getiOSVersion() {
        return iOSVersion;
    }

    /**
     * @return the value as the field is meant to show it
     */
    @GraphQLField("iOSVersion")
    @Deprecated
    public String getIOSVersion() {
        return "computed";
    }
}
