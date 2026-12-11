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
 * Whether a generated bean object model has an all-args constructor, the value of the {@code beanConstructor} option.
 */
public enum BeanConstructor {
    /** A bean has only the implicit no-arg constructor. */
    NONE,
    /** A bean has an explicit no-arg constructor and a constructor that takes every property in schema field order. */
    ALL_ARGS
}
