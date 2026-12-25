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
package io.micronaut.graphql.tools.client.testing;

import io.micronaut.core.annotation.Experimental;

/**
 * Computes the reply to a request. It runs on a virtual thread of the server, so it may block, sleep or wait for a latch without
 * holding up other requests, and it may throw.
 *
 * <p>A function that throws, an {@link Error} such as a failed assertion included, gets a {@code 500} that carries its message. A function that is interrupted by
 * {@link GraphQLStubServer#reset()} or {@link GraphQLStubServer#close()} should stop: its reply is dropped.</p>
 */
@Experimental
@FunctionalInterface
public interface ReplyFunction {

    /**
     * Returns the reply to {@code request}.
     *
     * @param request the request, already recorded
     * @return the reply
     * @throws Exception when the function fails, which the server answers with a {@code 500}
     */
    Reply reply(RecordedRequest request) throws Exception;
}
