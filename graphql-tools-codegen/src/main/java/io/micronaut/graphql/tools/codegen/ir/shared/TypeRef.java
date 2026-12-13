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
package io.micronaut.graphql.tools.codegen.ir.shared;

import io.micronaut.graphql.tools.codegen.ScalarWireForm;

import java.util.Objects;

/**
 * A reference to a type, with the nullability of the position that it is in: a {@code nullable} reference is a GraphQL type
 * without {@code !}. The IR keeps the nullability exactly; whether a non-null {@code Int}, {@code Float} or {@code Boolean} is a
 * primitive is a rule of the emitter, not a field here.
 */
public sealed interface TypeRef permits TypeRef.Builtin, TypeRef.Mapped, TypeRef.Reference, TypeRef.ListOf {

    /**
     * Whether the position accepts {@code null}.
     *
     * @return {@code true} for a type without {@code !}
     */
    default boolean isNullable() {
        if (this instanceof Builtin builtin) {
            return builtin.nullable();
        } else if (this instanceof Mapped mapped) {
            return mapped.nullable();
        } else if (this instanceof Reference reference) {
            return reference.nullable();
        }
        return ((ListOf) this).nullable();
    }

    /**
     * A built-in scalar.
     *
     * @param scalar   the scalar
     * @param nullable whether it accepts {@code null}
     */
    record Builtin(BuiltinScalar scalar, boolean nullable) implements TypeRef {

        /**
         * Creates the reference.
         *
         * @param scalar the built-in scalar
         * @param nullable whether the type is nullable
         */
        public Builtin {
            Objects.requireNonNull(scalar, "scalar");
        }
    }

    /**
     * A type that the {@code typeMappings} option maps to an external class: a custom scalar, a single field, or a type that the
     * schema defines but that is not generated.
     *
     * @param className the qualified name of the class
     * @param nullable  whether it accepts {@code null}
     * @param scalar    the SDL name of the custom scalar that a codec reads and writes in mode {@code CLIENT}, or {@code null}
     * @param wire      the wire form of that scalar, or {@code null} when it has none (a scalar that a {@code scalarCodecs} class reads
     *                  and writes, or no scalar)
     */
    record Mapped(String className, boolean nullable, String scalar, ScalarWireForm wire) implements TypeRef {

        /**
         * Creates the reference.
         *
         * @param className the Java class the scalar maps to
         * @param nullable whether the type is nullable
         * @param scalar the GraphQL scalar name
         * @param wire the wire form of the scalar
         */
        public Mapped {
            Objects.requireNonNull(className, "className");
            if (scalar == null && wire != null) {
                throw new IllegalArgumentException("wire needs scalar");
            }
        }

        /**
         * Creates a reference to a class whose JSON form is that of Micronaut Serialization.
         *
         * @param className the qualified name of the class
         * @param nullable  whether it accepts {@code null}
         */
        public Mapped(String className, boolean nullable) {
            this(className, nullable, null, null);
        }

        /**
         * The same reference with another nullability.
         *
         * @param nullable whether it accepts {@code null}
         * @return the reference
         */
        public Mapped withNullable(boolean nullable) {
            return new Mapped(className, nullable, scalar, wire);
        }
    }

    /**
     * A type that the generator produces: an enum, an input, a model, an interface or a union.
     *
     * @param target   the names of the referenced type
     * @param nullable whether it accepts {@code null}
     */
    record Reference(Names target, boolean nullable) implements TypeRef {

        /**
         * Creates the reference.
         *
         * @param target the names of the referenced type
         * @param nullable whether the type is nullable
         */
        public Reference {
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * A list.
     *
     * @param element  the type of the elements, with its own nullability
     * @param nullable whether the list accepts {@code null}
     */
    record ListOf(TypeRef element, boolean nullable) implements TypeRef {

        /**
         * Creates the reference.
         *
         * @param element the element type
         * @param nullable whether the list is nullable
         */
        public ListOf {
            Objects.requireNonNull(element, "element");
        }
    }
}
