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

import io.micronaut.context.annotation.Context;
import io.micronaut.context.annotation.EachProperty;
import io.micronaut.context.annotation.Parameter;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.bind.annotation.Bindable;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * One client under {@value #PREFIX}{@code .<name>}, which is injected with {@code @Named("<name>")}. It names its target with exactly
 * one of {@code service-id} and {@code url}, and sets the {@code endpoint} and {@code fail-on-error-status} that
 * {@code @GraphQLClient} sets with its members. It is checked when the application context starts, so a mistake in the configuration stops
 * the startup with a message that names the key, and not the first call of the client. Creating the configuration creates no client.
 *
 * @param name              the key of the client in the configuration
 * @param serviceId         the service id of {@code micronaut.http.services.<id>}, or null when the target is a URL
 * @param url               the URL of the server, or null when the target is a service id
 * @param endpoint          the path of the GraphQL endpoint, or null for {@code /graphql}
 * @param failOnErrorStatus whether a 4xx or 5xx response with a GraphQL body fails a call, {@code false} by default
 */
@Internal
@Context
@EachProperty(NamedClientConfiguration.PREFIX)
record NamedClientConfiguration(@Parameter String name, @Nullable String serviceId, @Nullable String url, @Nullable String endpoint,
                                @Bindable(defaultValue = "false") boolean failOnErrorStatus) {

    /** The prefix of the named clients. */
    static final String PREFIX = GraphQLClientConfiguration.PREFIX + ".clients";

    NamedClientConfiguration {
        String key = PREFIX + "." + name;
        if (name.chars().noneMatch(Character::isLetterOrDigit)) {
            throw new ConfigurationException(PREFIX + ".<name>: the name of a client must contain a letter or a digit, found \"" + name + "\"");
        }
        if (serviceId != null && url != null) {
            throw new ConfigurationException(key + ": set exactly one of service-id and url, not both");
        }
        if (serviceId == null && url == null) {
            throw new ConfigurationException(key + ": set one of service-id and url");
        }
        if (serviceId != null) {
            if (serviceId.isBlank()) {
                throw new ConfigurationException(key + ".service-id must not be blank");
            }
            if (isHttp(serviceId.trim())) {
                throw new ConfigurationException(key + ".service-id is a URL: use the url key");
            }
        } else {
            requireServerUrl(key + ".url", url);
        }
        if (endpoint != null && endpoint.isBlank()) {
            throw new ConfigurationException(key + ".endpoint must not be blank");
        }
    }

    /**
     * @return the key of the registry that this client is
     */
    ClientKey key() {
        return ClientKey.of(serviceId != null ? serviceId : url, endpoint, failOnErrorStatus);
    }

    private static void requireServerUrl(String key, String url) {
        if (url.isBlank()) {
            throw new ConfigurationException(key + " must not be blank");
        }
        String candidate = url.trim();
        if (!isHttp(candidate) || !hasHost(candidate)) {
            throw new ConfigurationException(key + " must be an absolute http or https URL with a host: " + url);
        }
    }

    private static boolean isHttp(String value) {
        return value.startsWith("http://") || value.startsWith("https://");
    }

    private static boolean hasHost(String url) {
        try {
            return new URI(url).getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
