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
 * The type that the request span extension points of the OpenTelemetry module are declared for: {@link
 * io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest}, with which an application adds attributes to the request span
 * ({@code AttributesExtractor} beans) or replaces its name ({@code SpanNameExtractor} bean).
 *
 * <p><b>Audience.</b> Public API, experimental. An application reads the request in an extractor bean; it never implements
 * the type.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.opentelemetry;

import org.jspecify.annotations.NullMarked;
