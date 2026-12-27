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
 * The annotations an application puts on its resolver classes, methods, parameters and input classes: for example
 * {@link io.micronaut.graphql.tools.annotation.GraphQLRootResolver}, {@link io.micronaut.graphql.tools.annotation.GraphQLTypeResolver},
 * {@link io.micronaut.graphql.tools.annotation.GraphQLInput}, {@link io.micronaut.graphql.tools.annotation.GraphQLField},
 * {@link io.micronaut.graphql.tools.annotation.GraphQLArgument}, {@link io.micronaut.graphql.tools.annotation.GraphQLContextValue}, {@link io.micronaut.graphql.tools.annotation.GraphQLIgnore},
 * {@link io.micronaut.graphql.tools.annotation.GraphQLSchemaCoordinate} and {@link io.micronaut.graphql.tools.annotation.GraphQLType}.
 *
 * <p><b>Audience.</b> Public API. Application code imports the annotations of this package. The bean condition behind the resolver
 * annotations is internal.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.annotation;

import org.jspecify.annotations.NullMarked;
