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
package io.micronaut.graphql.tools.security;

import io.micronaut.context.annotation.Executable;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.annotation.GraphQLType;
import io.micronaut.security.annotation.Secured;

/**
 * A record whose getter renames the property that its guarded accessor reads.
 *
 * @param raw the raw value
 */
@GraphQLType
public record RenamedByGetterRecord(String raw) {
    /**
     * @return the value
     */
    @Override
    @Secured("ROLE_X")
    @Executable
    public String raw() {
        return raw;
    }

    /**
     * @return the value
     */
    @GraphQLField("other")
    public String getRaw() {
        return "getter " + raw;
    }
}
