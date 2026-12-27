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
 * The public type of the binding rules module: {@link io.micronaut.graphql.tools.binding.BindingCode}, the one registry
 * of the codes of the strict checks and of the startup and compile-time failures.
 *
 * <p><b>Audience.</b> Public. The rules themselves are in the {@code internal} packages below this one. Applications
 * get this module as a transitive dependency of {@code micronaut-graphql-tools}.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.binding;

import org.jspecify.annotations.NullMarked;
