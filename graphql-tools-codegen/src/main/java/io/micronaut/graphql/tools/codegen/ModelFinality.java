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
 * Whether a generated bean model class can be extended, the value of the {@code modelFinality} option. It applies to server mode with
 * {@code modelStyle} {@code BEAN} and to Java and Kotlin. Records, data classes and input types are final in every case.
 */
public enum ModelFinality {
    /** A bean model class is final. The default. */
    FINAL,
    /**
     * A bean model class is not final (open in Kotlin), and under {@code sealedAbstractTypes} {@code AUTO} a permitted member is
     * {@code non-sealed}. The getters stay final and {@code equals} compares the classes, so a subclass instance is not equal to a base
     * instance. Dropping the modifier is a one-way change for code that extends the model.
     */
    OPEN
}
