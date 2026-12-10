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
/**
 * Rules that the code generator shares between lowering and emission: the names of bean accessors and properties, the translation
 * of Java language types to their Kotlin names, and the JVM types and parameter slots of a Kotlin position.
 *
 * <p><b>Audience.</b> Internal. Not part of the API.</p>
 */
package io.micronaut.graphql.tools.codegen.internal;
