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
package io.micronaut.graphql.tools.internal.http;

import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.RequiresGraphQL;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.RequiresLibraryHttp;
import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;

/**
 * With {@code micronaut.graphql.tools.http.get.enabled=false}, answers every {@code GET} at {@code graphql.path} with
 * {@code 405} and {@code Allow: POST}. A filter runs before the router binds the parameters of the route, so a {@code GET}
 * without a {@code query} is refused too, and nothing of the request is read.
 */
@Internal
@ServerFilter(value = "${graphql.path:/graphql}", methods = HttpMethod.GET)
@RequiresGraphQL
@RequiresLibraryHttp
@Requires(property = GraphQLToolsConfiguration.HTTP_GET_ENABLED, value = StringUtils.FALSE)
public final class GetRefusalFilter {

    private final GraphQLJsonSerializer serializer;

    GetRefusalFilter(GraphQLJsonSerializer serializer) {
        this.serializer = serializer;
    }

    /**
     * @param request the request
     * @return the refusal
     */
    @RequestFilter
    public HttpResponse<?> refuse(HttpRequest<?> request) {
        return GraphQLHttpResponses.methodNotAllowed(serializer, request, "GET is not allowed at this endpoint. Send the request with POST.");
    }
}
