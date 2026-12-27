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
 * The scalars that the module registers: {@link io.micronaut.graphql.tools.scalars.StandardScalar} lists them with their
 * ids, default names and Java classes. The configuration under {@code micronaut.graphql.tools.scalars} renames a scalar, changes
 * the wire format of a {@code java.time} scalar or turns a scalar off; {@link io.micronaut.graphql.tools.scalars.ScalarsConfiguration}
 * and {@link io.micronaut.graphql.tools.scalars.ScalarConfiguration} bind it.
 *
 * <p><b>Audience.</b> Public API. An application reads the enum; it never calls into the implementation.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.scalars;

import org.jspecify.annotations.NullMarked;
