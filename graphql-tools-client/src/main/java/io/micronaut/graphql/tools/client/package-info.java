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
 * The root of the GraphQL client API: the types that an application uses to call a GraphQL server. The annotations and the
 * exceptions are in the packages below this one, and the implementation is in the {@code internal} packages.
 *
 * <p>{@link io.micronaut.graphql.tools.client.GraphQLRequest} describes a call and
 * {@link io.micronaut.graphql.tools.client.GraphQLResponse} is its result, with
 * {@link io.micronaut.graphql.tools.client.GraphQLError} entries. {@link io.micronaut.graphql.tools.client.OperationDescriptor}
 * describes an operation that the generated request classes implement, to execute with the client or to decode with a transport of your own. {@link io.micronaut.graphql.tools.client.OperationType},
 * {@link io.micronaut.graphql.tools.client.GraphQLMediaTypes} and {@link io.micronaut.graphql.tools.client.GraphQLClientAttributes}
 * name the kinds, the media types and the request attributes. {@link io.micronaut.graphql.tools.client.InputValue} is the value of a
 * nullable variable or input field that tells a left-out value from an explicit {@code null}.
 * {@link io.micronaut.graphql.tools.client.ScalarCodec} is the base of the codecs that the code generator writes for custom scalars.
 * {@link io.micronaut.graphql.tools.client.OtherType} marks the fallback member of an abstract selection that the code generator writes.</p>
 *
 * <p><b>Audience.</b> Mixed. An application imports the public types from here; {@code DescriptorJson} is {@code @Internal}.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.client;

import org.jspecify.annotations.NullMarked;
