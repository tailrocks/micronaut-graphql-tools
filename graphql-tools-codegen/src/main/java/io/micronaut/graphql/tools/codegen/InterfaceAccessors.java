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
package io.micronaut.graphql.tools.codegen;

/**
 * The accessor names of an object type that is generated as an interface (the {@code interfaceTypes} option), the value of the
 * {@code interfaceAccessors} option. It is independent of {@code modelStyle}: the models are generated code, but a class that
 * implements the interface is hand-written, and it has the accessors of this option. An SDL interface and a union keep following
 * {@code modelStyle}, because the generated models implement them. Kotlin interfaces declare properties in every case, and the
 * option changes nothing there.
 */
public enum InterfaceAccessors {
    /** The accessors of {@link ModelStyle}: {@code id()} for {@code RECORD}, {@code getId()} for {@code BEAN}. The default. */
    FOLLOW_MODEL_STYLE,
    /** {@code id()}, and in Java the interface carries {@code @AccessorsStyle(readPrefixes = "")}, so a record can implement it. */
    FLUENT,
    /** {@code getId()}, the names that {@code modelStyle} {@code BEAN} writes (also {@code getActive()} for a boolean). */
    BEAN
}
