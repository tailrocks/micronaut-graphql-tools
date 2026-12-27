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
 * The per-execution seam of the library's invocation: the beans that add values to the GraphQL context of each operation, the beans that set the locale, execution id, root or local context of its input, the beans that change the options of one batch loader, the beans that decorate the fetchers of selected fields, the beans that observe each request,
 * the read-only view of the operation that they receive and the public error codes of the execution. Key types: {@link io.micronaut.graphql.tools.execution.GraphQLContextContributor}, {@link io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor}, {@link io.micronaut.graphql.tools.execution.GraphQLProtectionListener}, {@link io.micronaut.graphql.tools.execution.GraphQLExecutionRequest}, {@link io.micronaut.graphql.tools.execution.GraphQLTransport}, {@link io.micronaut.graphql.tools.execution.GraphQLExecutionErrors}, {@link io.micronaut.graphql.tools.execution.DataLoaderBatchStatistics}, {@link io.micronaut.graphql.tools.execution.GraphQLDataLoaderOptionsCustomizer}, {@link io.micronaut.graphql.tools.execution.GraphQLFieldFetcherDecorator}, {@link io.micronaut.graphql.tools.execution.GraphQLRequestObserver}, {@link io.micronaut.graphql.tools.execution.GraphQLSharedLoaderListener}, {@link io.micronaut.graphql.tools.execution.GraphQLSharedCachePartitioner}, {@link io.micronaut.graphql.tools.execution.FieldDescriptor}.
 *
 * <p><b>Audience.</b> Public API. An application implements {@code GraphQLContextContributor}, {@code GraphQLExecutionInputContributor}, {@code GraphQLFieldFetcherDecorator} or {@code GraphQLRequestObserver} as a bean and reads the request view.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.execution;

import org.jspecify.annotations.NullMarked;
