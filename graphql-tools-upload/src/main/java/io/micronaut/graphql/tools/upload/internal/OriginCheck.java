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
import io.micronaut.http.server.util.HttpHostResolver;

import java.net.URI;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@code http.csrf-protection}: a browser sends a multipart form of any page without asking the server first, so the page
 * named by {@code Origin} must be the server's own or one that {@code micronaut.server.cors} lists by name.
 */
@Internal
final class OriginCheck {

    private final Set<String> listed;
    private final HttpHostResolver hosts;

    OriginCheck(HttpServerConfiguration server, HttpHostResolver hosts) {
        this.hosts = hosts;
        this.listed = !server.getCors().isEnabled() ? Set.of() : server.getCors().getConfigurations().values().stream()
                .flatMap(cors -> cors.getAllowedOrigins().stream())
                .collect(Collectors.toUnmodifiableSet());
    }

    boolean allows(HttpRequest<?> request) {
        String origin = request.getHeaders().get(HttpHeaders.ORIGIN);
        // no header: not a browser acting for a page of another origin
        return origin == null || listed.contains(origin) || ownPage(origin, request);
    }

    // the server's own origin as Micronaut resolves it, micronaut.server.host-resolution and the headers of a proxy included
    private boolean ownPage(String origin, HttpRequest<?> request) {
        try {
            URI page = URI.create(origin);
            URI own = URI.create(hosts.resolve(request));
            if (page.getHost() == null || !page.getHost().equalsIgnoreCase(own.getHost()) || port(page) != port(own)) {
                return false;
            }
            // a proxy that ends TLS may not say so: an https page of the own host is taken, an http page of an https server not
            return isHttps(page) || !isHttps(own) && !request.isSecure();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isHttps(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme());
    }

    /** @return the port, or -1 for the default one of the scheme */
    private static int port(URI uri) {
        return uri.getPort() == (isHttps(uri) ? 443 : 80) ? -1 : uri.getPort();
    }
}
