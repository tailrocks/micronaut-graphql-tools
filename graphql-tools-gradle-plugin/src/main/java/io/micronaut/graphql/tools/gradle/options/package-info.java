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
 * The enums of the Gradle plugin that mirror the enum options of the generator's {@code Options} that both modes read (the client-only ones are in the package {@code client}): a {@code codegen} spec sets
 * {@code language = Language.KOTLIN} instead of a string. Each enum has the constants of the generator's enum of the same name,
 * and a test fails when they differ.
 *
 * <p><b>Audience.</b> Build-tool surface. The enum constant names are supported; the Java types are build-tool internals, not frozen for 1.0. A build script imports the enums to set the options of a spec.</p>
 */
package io.micronaut.graphql.tools.gradle.options;
