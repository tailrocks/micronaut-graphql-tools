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
package io.micronaut.graphql.tools.mapping.typeclass;

import io.micronaut.core.annotation.Introspected;

/**
 * Types for the ordering of the permitted-type lookup: a class is preferred to a contract that names the same type.
 */
public final class OrderedPermittedTypes {

    private OrderedPermittedTypes() {
    }

    /** A sealed type whose permitted members are the two contracts. */
    public sealed interface OrderedNode permits Contracts.Upsilon, Phi {
        String getTitle();
    }

    /** Holds a contract and, apart from it, a class that share the simple name {@code Upsilon}. */
    public static final class Contracts {
        private Contracts() {
        }

        /** The contract. */
        @Introspected
        public non-sealed interface Upsilon extends OrderedNode {
        }
    }

    /** The class named like the contract. */
    public static final class Classes {
        private Classes() {
        }

        /** The class. */
        @Introspected
        public static final class Upsilon implements Contracts.Upsilon {
            @Override
            public String getTitle() {
                return "upsilon";
            }

            /**
             * Declared by the class only, so the object type binds only when the class is selected.
             *
             * @return a value only the class has
             */
            public String getExtra() {
                return "only on the class";
            }
        }
    }

    /** A contract that no class names: only a hand-written class with another name implements it. */
    @Introspected
    public non-sealed interface Phi extends OrderedNode {
    }

    /** The hand-written class of the contract. */
    public static final class PhiHandWritten implements Phi {
        @Override
        public String getTitle() {
            return "phi";
        }
    }
}
