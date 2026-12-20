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
package io.micronaut.graphql.tools.gradle.options;

/**
 * The accessor names of an object type that is generated as an interface. The constant names are the values of the generator's option
 * of the same name.
 */
public enum InterfaceAccessors {

    /** The accessors of {@code modelStyle}, the default. */
    FOLLOW_MODEL_STYLE,
    /** {@code id()}, with {@code @AccessorsStyle(readPrefixes = "")} in Java, so a record can implement the interface. */
    FLUENT,
    /** {@code getId()}, the names of the {@code BEAN} model style. */
    BEAN
}
