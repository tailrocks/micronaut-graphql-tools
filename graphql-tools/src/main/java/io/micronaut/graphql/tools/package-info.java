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
 * The root package of the runtime library. It holds no types: the public API is in the sub-packages
 * {@code annotation}, {@code config}, {@code customizer}, {@code directive}, {@code error}, {@code exceptions},
 * {@code execution}, {@code input}, {@code manifest}, {@code mapping}, {@code resolver} and {@code websocket}.
 *
 * <p>{@code exceptions} holds the types the library throws, which an application catches ({@code SchemaBindingException});
 * {@code error} is the error-handling SPI an application implements, to map the exceptions that resolvers throw to GraphQL
 * errors.</p>
 *
 * <p><b>Audience.</b> Public API (a namespace only). The implementation is in {@code io.micronaut.graphql.tools.internal}.</p>
 */
@NullMarked
package io.micronaut.graphql.tools;

import org.jspecify.annotations.NullMarked;
