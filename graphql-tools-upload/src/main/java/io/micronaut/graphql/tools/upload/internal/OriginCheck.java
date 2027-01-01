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
package io.micronaut.graphql.tools.upload.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.server.HttpServerConfiguration;

import java.net.URI;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@code upload.check-origin}: a browser sends a multipart form of any page without asking the server first, so the page
 * named by {@code Origin} must be the server's own or one that {@code micronaut.server.cors} lists by name.
 */
@Internal
final class OriginCheck {

    private final Set<String> listed;

    OriginCheck(HttpServerConfiguration server) {
        this.listed = !server.getCors().isEnabled() ? Set.of() : server.getCors().getConfigurations().values().stream()
                .flatMap(cors -> cors.getAllowedOrigins().stream())
                .collect(Collectors.toUnmodifiableSet());
    }

    boolean allows(HttpRequest<?> request) {
        String origin = request.getHeaders().get(HttpHeaders.ORIGIN);
        // no header: not a browser acting for a page of another origin
        return origin == null || listed.contains(origin) || ownPage(origin, request);
    }

    private static boolean ownPage(String origin, HttpRequest<?> request) {
        String host = request.getHeaders().get(HttpHeaders.HOST);
        try {
            URI page = URI.create(origin);
            return host != null && host.equalsIgnoreCase(page.getAuthority())
                    && !("http".equalsIgnoreCase(page.getScheme()) && cameByHttps(request));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // the first value of the header is the client's side of the chain of proxies
    private static boolean cameByHttps(HttpRequest<?> request) {
        String forwarded = request.getHeaders().get("X-Forwarded-Proto");
        return request.isSecure() || forwarded != null && "https".equalsIgnoreCase(forwarded.split(",", 2)[0].trim());
    }
}
