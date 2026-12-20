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
 * A preset of options, the value of the {@code compatibility} option. A preset only changes the defaults of other options: an option
 * that is set explicitly always wins.
 */
public enum Compatibility {
    /** No preset: every option has its own default. */
    NONE,
    /**
     * The shape of the output of a third-party generator: {@code modelStyle} {@code BEAN}, {@code resolverReturnType}
     * {@code COMPLETION_STAGE}, {@code environmentParameter} {@code true} and {@code throwsException} {@code true}.
     */
    THIRD_PARTY_CODEGEN,
    /**
     * The shape of the output of a generated-types client, which the migration page of the guide describes: {@code clientStyle}
     * {@code APOLLO_LEGACY}, {@code clientPackageLayout} {@code SPLIT}, {@code operationPackages} {@code SOURCE},
     * {@code unmappedScalars} {@code OBJECT} and {@code deprecatedRequiredInputs} {@code ALLOW}. It needs mode {@code CLIENT}.
     */
    GENERATED_TYPES_CLIENT
}
