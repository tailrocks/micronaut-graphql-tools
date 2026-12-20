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
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.RequiresLibraryHttp;
import io.micronaut.graphql.tools.internal.ws.ApolloWsConfiguration;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.annotation.RequestFilter;
import io.micronaut.http.annotation.ServerFilter;
import io.micronaut.http.server.HttpServerConfiguration;

import java.util.HashSet;
import java.util.Set;

/**
 * With {@code micronaut.graphql.tools.http.get.enabled=false}, answers every {@code GET} at {@code graphql.path} with
 * {@code 405} and {@code Allow: POST}. A filter runs before the router binds the parameters of the route, so a {@code GET}
 * without a {@code query} is refused too, and nothing of the request is read.
 *
 * <p>The handshake of a WebSocket is a {@code GET} too. It is let through only where a WebSocket endpoint of the library
 * ({@code graphql.graphql-ws.path}, {@code graphql.graphql-apollo-ws.path}) is enabled at the path of the request, which can be
 * {@code graphql.path} itself, and only when the request has the two headers that the server itself reads to start a handshake:
 * {@code Connection} with the token {@code upgrade} and {@code Upgrade} with the token {@code websocket}. The Netty server hands such a
 * request to the WebSocket endpoint of the path and never to the {@code GET} route, so the exemption cannot run an operation; a
 * request with only one of the headers, or at a path without such an endpoint, is refused like any other {@code GET}.</p>
 */
@Internal
@ServerFilter(value = "${graphql.path:/graphql}", methods = HttpMethod.GET)
@RequiresGraphQL
@RequiresLibraryHttp
@Requires(property = GraphQLToolsConfiguration.HTTP_GET_ENABLED, value = StringUtils.FALSE)
public final class GetRefusalFilter {

    private final GraphQLJsonSerializer serializer;
    private final Set<String> webSocketPaths = new HashSet<>();

    GetRefusalFilter(GraphQLJsonSerializer serializer, GraphQLWsConfiguration graphQLWs, ApolloWsConfiguration apolloWs,
                     HttpServerConfiguration server) {
        this.serializer = serializer;
        // request.getPath() includes micronaut.server.context-path, the configured paths of the endpoints do not
        String contextPath = server.getContextPath() == null || "/".equals(server.getContextPath()) ? "" : withoutTrailingSlash(server.getContextPath());
        if (graphQLWs.isEnabled()) {
            webSocketPaths.add(withoutTrailingSlash(contextPath + graphQLWs.getPath()));
        }
        if (apolloWs.isEnabled()) {
            webSocketPaths.add(withoutTrailingSlash(contextPath + apolloWs.getPath()));
        }
    }

    /**
     * @param request the request
     * @return the refusal, or null for the handshake of a WebSocket endpoint of the library
     */
    @RequestFilter
    @Nullable
    public HttpResponse<?> refuse(HttpRequest<?> request) {
        if (!webSocketPaths.isEmpty() && isHandshake(request) && webSocketPaths.contains(withoutTrailingSlash(request.getPath()))) {
            return null;
        }
        return GraphQLHttpResponses.methodNotAllowed(serializer, request, "GET is not allowed at this endpoint. Send the request with POST.");
    }

    private static boolean isHandshake(HttpRequest<?> request) {
        HttpHeaders headers = request.getHeaders();
        return hasToken(headers, HttpHeaders.CONNECTION, "upgrade") && hasToken(headers, HttpHeaders.UPGRADE, "websocket");
    }

    private static boolean hasToken(HttpHeaders headers, String name, String token) {
        for (String line : headers.getAll(name)) {
            for (String part : line.split(",")) {
                if (part.trim().equalsIgnoreCase(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String withoutTrailingSlash(String path) {
        return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
