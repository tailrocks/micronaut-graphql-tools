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
package io.micronaut.graphql.tools.client.observer;

import io.micronaut.core.annotation.Experimental;

/**
 * How a GraphQL client call ended, as {@link GraphQLClientObserver#end} reports it.
 *
 * <p>The type is experimental, as {@link GraphQLClientObserver} is.</p>
 *
 * @since 2.0.0
 */
@Experimental
public enum GraphQLClientOutcome {

    /** The call returned a GraphQL response without errors. */
    SUCCESS,

    /** The call failed, was cancelled, or returned a GraphQL response with errors. */
    ERROR
}
