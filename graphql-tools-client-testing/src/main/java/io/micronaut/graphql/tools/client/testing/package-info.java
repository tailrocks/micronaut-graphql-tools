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
 * A stub GraphQL server for tests of code that calls a GraphQL server: {@link io.micronaut.graphql.tools.client.testing.GraphQLStubServer}
 * answers canned or computed {@link io.micronaut.graphql.tools.client.testing.Reply replies} on one exact path, and records each
 * request that reaches it as a {@link io.micronaut.graphql.tools.client.testing.RecordedRequest} when it arrives. A
 * {@link io.micronaut.graphql.tools.client.testing.RequestMatcher} picks the rule that answers, and a
 * {@link io.micronaut.graphql.tools.client.testing.ReplyFunction} computes a reply that may block.
 *
 * <p>{@link io.micronaut.graphql.tools.client.testing.GraphQLFixtures} decodes a recorded response through an operation descriptor or
 * sends it as a reply, and {@link io.micronaut.graphql.tools.client.testing.WireAssertions} compares what a client sent with expected
 * JSON. Only these two classes use the client; the rest needs the JDK and the JSON tree API of Micronaut.</p>
 *
 * <p>The server is built on the JDK {@code HttpServer}: no Micronaut server and no Netty are involved, and the module needs no
 * application context. It speaks HTTP/1.1 without TLS.</p>
 *
 * <p><b>Audience.</b> Public API, for test code. An application never uses it in production code.</p>
 *
 * <p>Every public type of this package is experimental: the kit is new, and its types may change, a record by getting more
 * components.</p>
 */
@NullMarked
package io.micronaut.graphql.tools.client.testing;

import org.jspecify.annotations.NullMarked;
