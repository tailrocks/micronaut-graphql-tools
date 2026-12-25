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

import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;

/**
 * A record whose component and whose method of the name of a Kotlin accessor both name the same field. The accessor is declared,
 * so it takes no annotation from the component.
 *
 * @param iOSVersion the raw value
 */
@GraphQLType
public record AnnotatedComputedDevice(@GraphQLField("iOSVersion") String iOSVersion) {

    /**
     * @return the raw value
     */
    @Override
    public String iOSVersion() {
        return iOSVersion;
    }

    /**
     * @return the value as the field is meant to show it
     */
    @GraphQLField("iOSVersion")
    public String getIOSVersion() {
        return "computed " + iOSVersion;
    }
}
