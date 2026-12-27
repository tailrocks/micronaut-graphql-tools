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
 * The observer of the calls of a GraphQL client: {@link io.micronaut.graphql.tools.client.observer.GraphQLClientObserver} sees the start
 * and the end of each call, with its {@link io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome}, and the HTTP response
 * when there is one. An application registers one on the builder of a client or as a bean.
 *
 * <p><b>Audience.</b> Public API. An application implements the observer to time calls or to read response headers.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.client.observer;

import org.jspecify.annotations.NullMarked;
