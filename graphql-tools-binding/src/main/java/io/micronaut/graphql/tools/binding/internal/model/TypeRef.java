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
package io.micronaut.graphql.tools.binding.internal.model;

import io.micronaut.core.annotation.Internal;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A reference to a Java type, as a name and its type arguments.
 *
 * @param rawName       the binary name of the class, without type arguments (the immediate component type for an array)
 * @param typeArguments the type arguments
 * @param nullability   whether the position accepts {@code null}
 * @param primitive     whether the named type is a primitive
 * @param kotlin        whether {@code nullability} is the compile-time nullability of a Kotlin type, which the rules check
 *                      against the schema; the nullability of a Java annotation never is
 * @param componentType the immediate component of an array, null for any other type
 */
@Internal
public record TypeRef(String rawName, List<TypeRef> typeArguments, Nullability nullability, boolean primitive,
                      boolean kotlin, @Nullable TypeRef componentType) {

    public TypeRef {
        typeArguments = List.copyOf(typeArguments);
    }

    public TypeRef(String rawName, List<TypeRef> typeArguments, Nullability nullability, boolean primitive, boolean array, boolean kotlin) {
        this(rawName, typeArguments, nullability, primitive, kotlin,
                array ? new TypeRef(rawName, typeArguments, Nullability.UNKNOWN, primitive, kotlin, null) : null);
    }

    /**
     * @param rawName       the binary name of the class
     * @param typeArguments the type arguments
     * @param nullability   whether the position accepts {@code null}
     * @param primitive     whether the type is a primitive
     * @param array         whether the type is an array
     */
    public TypeRef(String rawName, List<TypeRef> typeArguments, Nullability nullability, boolean primitive, boolean array) {
        this(rawName, typeArguments, nullability, primitive, array, false);
    }

    public boolean array() {
        return componentType != null;
    }

    /**
     * @param rawName the binary name of a class
     * @return a reference without type arguments and without a nullability declaration
     */
    public static TypeRef of(String rawName) {
        return new TypeRef(rawName, List.of(), Nullability.UNKNOWN, false, false);
    }
}
