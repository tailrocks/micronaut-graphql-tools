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
package io.micronaut.graphql.tools.internal.execution.disconnect;

import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Order;
import io.micronaut.core.order.Ordered;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.http.server.annotation.PreMatching;
import io.micronaut.http.server.netty.NettyHttpRequest;

/**
 * Keeps the request that the server made in its own attributes, before the filters of the application run. A filter may
 * pass on {@code request.mutate()}, which shares these attributes and gives no access to its connection, also when it
 * replaces the body.
 * <p>
 * It runs for every path and before the route is matched: a filter of the application with {@code @PreMatching} mutates
 * the request at that point already, {@code graphql.path} may be written without a leading or with a trailing slash, and a
 * route of the application may call {@code GraphQLInvocation} itself. It costs one attribute write for each request.
 */
@Internal
@ServerFilter("/**")
@Requires(classes = NettyHttpRequest.class)
final class ReceivedRequestFilter {

    static final String ATTRIBUTE = "micronaut.graphql.tools.received-request";

    @RequestFilter
    @PreMatching
    @Order(Ordered.HIGHEST_PRECEDENCE)
    void keep(HttpRequest<?> request) {
        request.setAttribute(ATTRIBUTE, request);
    }
}
