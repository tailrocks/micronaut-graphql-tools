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
package io.micronaut.graphql.tools.client.registry;

import io.micronaut.graphql.tools.client.GraphQLHttpClient;

/**
 * Returns a {@link GraphQLHttpClient} for a service id or a URL that is known at run time. The client is the one that
 * {@code @GraphQLClient("<id>")} injects: the same transport resolution (so {@code micronaut.http.services.<id>.*}, client filters and
 * TLS apply), the same {@code GraphQLClientObserver} beans, the same session cookie limits and the same checks of the service URL.
 *
 * <p>Clients are cached by key, which is the service id or URL and the endpoint, so a second call with the same key returns the same
 * instance, also from concurrent threads: one client is created for a key. A client is created on the first call that needs it, so the
 * registry costs nothing at startup. The clients are owned by the registry and closed with the application context: after the context
 * closes, {@link #forService(String)} throws an {@link IllegalStateException}, and a client that was handed out earlier sends nothing and
 * fails each call with an {@link IllegalStateException}. A client of the registry has no {@code close()} of its own.</p>
 *
 * <p>A client that is configured under {@code micronaut.graphql.tools.client.clients.<name>} is the client of the registry for the same
 * key.</p>
 *
 * @since 2.0.0
 */
public interface GraphQLHttpClients {

    /**
     * Returns the client of a service id or a URL, with the endpoint {@code /graphql}.
     *
     * @param serviceIdOrUrl the service id of {@code micronaut.http.services.<id>}, or the URL of the server (a URL has the scheme
     *                       {@code http} or {@code https}); it is trimmed, and a trailing slash of a URL does not make another key
     * @return the client of the key, always the same instance for a key
     * @throws NullPointerException     when the argument is {@code null}
     * @throws IllegalArgumentException when the argument is blank
     * @throws IllegalStateException    when the application context is closed
     * @throws io.micronaut.context.exceptions.ConfigurationException when the service is configured with a URL that has a path, which
     *                                  belongs to {@code micronaut.http.services.<id>.path}
     */
    GraphQLHttpClient forService(String serviceIdOrUrl);

    /**
     * Returns the client of a service id or a URL, with the given endpoint.
     *
     * @param serviceIdOrUrl the service id or the URL, as in {@link #forService(String)}
     * @param endpoint       the path of the GraphQL endpoint, with or without the leading slash; it goes under the base path of the
     *                       service, as the {@code endpoint} of {@code @GraphQLClient} does
     * @return the client of the key, always the same instance for a key
     * @throws NullPointerException     when an argument is {@code null}
     * @throws IllegalArgumentException when an argument is blank
     * @throws IllegalStateException    when the application context is closed
     * @throws io.micronaut.context.exceptions.ConfigurationException when the service is configured with a URL that has a path
     */
    GraphQLHttpClient forService(String serviceIdOrUrl, String endpoint);
}
