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
 * The customizer interfaces: beans that change the {@code GraphQL} builder, the schema, the runtime wiring, the type definition registry or the schema mapping dictionary. Key types: {@link io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer}, {@link io.micronaut.graphql.tools.customizer.GraphQLSchemaCustomizer}, {@link io.micronaut.graphql.tools.customizer.GraphQLRuntimeWiringCustomizer}, {@link io.micronaut.graphql.tools.customizer.GraphQLTypeDefinitionRegistryCustomizer}, {@link io.micronaut.graphql.tools.customizer.GraphQLSchemaMappingDictionaryCustomizer}.
 *
 * <p><b>Audience.</b> Public API. An application implements these interfaces as beans.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.customizer;

import org.jspecify.annotations.NullMarked;
