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

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLIgnore;
import io.micronaut.graphql.tools.annotation.GraphQLType;

/**
 * A record read without prefixes, with an ignored getter that names another field.
 *
 * @param raw the raw value
 */
@GraphQLType
@AccessorsStyle(readPrefixes = "")
public record FluentIgnoredGetterRecord(String raw) {
    /**
     * @return the value
     */
    @GraphQLIgnore
    @GraphQLField("case")
    public String getRaw() {
        return "computed " + raw;
    }
}
