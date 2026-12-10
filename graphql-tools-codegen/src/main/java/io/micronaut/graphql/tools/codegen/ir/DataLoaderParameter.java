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
package io.micronaut.graphql.tools.codegen.ir;

import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;

import java.util.Objects;

/**
 * A {@code DataLoader<Key, Value>} parameter of a contract method, from the option {@code dataLoaderParameters}.
 *
 * @param name  the name of the loader, which is the name of the parameter
 * @param key   the key type
 * @param value the value type
 */
public record DataLoaderParameter(String name, TypeRef key, TypeRef value) {

    /**
     * Creates the parameter.
     */
    public DataLoaderParameter {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
    }
}
