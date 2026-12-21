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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.util.Objects;

/**
 * What makes one client of the registry: the service id or the URL, the path of the endpoint, and whether an error status fails a call.
 * The target and the endpoint are normalized, so that the spellings of one key are one key.
 *
 * @param target            the service id, or the URL of the server without a trailing slash
 * @param endpoint          the path of the endpoint, which starts with a slash
 * @param failOnErrorStatus whether a 4xx or 5xx response with a GraphQL body fails a call
 */
@Internal
record ClientKey(String target, String endpoint, boolean failOnErrorStatus) {

    /**
     * Normalizes the parts of a key.
     *
     * @param serviceIdOrUrl    the service id or the URL
     * @param endpoint          the endpoint, or {@code null} for {@code /graphql}
     * @param failOnErrorStatus whether an error status fails a call
     * @return the key
     * @throws NullPointerException     when the service id or URL is {@code null}
     * @throws IllegalArgumentException when the service id, the URL or the endpoint is blank
     */
    static ClientKey of(String serviceIdOrUrl, @Nullable String endpoint, boolean failOnErrorStatus) {
        Objects.requireNonNull(serviceIdOrUrl, "serviceIdOrUrl");
        String target = serviceIdOrUrl.trim();
        if (target.isEmpty()) {
            throw new IllegalArgumentException("serviceIdOrUrl must not be blank");
        }
        if (endpoint != null && endpoint.isBlank()) {
            throw new IllegalArgumentException("endpoint must not be blank");
        }
        if (target.startsWith("http://") || target.startsWith("https://")) {
            target = target.replaceFirst("/+$", "");
        }
        return new ClientKey(target, ServiceEndpoints.httpPath(endpoint == null ? null : endpoint.trim()), failOnErrorStatus);
    }
}
