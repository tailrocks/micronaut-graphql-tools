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

import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestObserver;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientRegistry;
import io.micronaut.http.client.HttpVersionSelection;
import jakarta.inject.Singleton;

import java.time.Clock;
import java.util.Collection;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Builds the {@link GraphQLHttpClient} of an injection point and of a key of the registry. The two share everything but the lookup of the
 * transport and the check on closing: the transport is the HTTP client that the registry of Micronaut returns for the service, so
 * discovery, load balancing, filters and TLS apply as for any Micronaut HTTP client; the request path is the endpoint, which Micronaut
 * puts under the base path of the service, see {@link ServiceEndpoints}; and the session cookie limits come from
 * {@link GraphQLClientConfiguration}.
 */
@Internal
@Singleton
final class ClientAssembler {

    // the selection that the registry of Micronaut derives for an annotation that sets no version: the same as for @GraphQLClient, which has no such member
    private static final HttpVersionSelection DEFAULT_VERSION = HttpVersionSelection.forClientAnnotation(AnnotationMetadata.EMPTY_METADATA);

    private final HttpClientRegistry<?> transports;
    private final GraphQLCodec codec;
    private final GraphQLClientConfiguration configuration;
    private final ServiceEndpoints endpoints;

    ClientAssembler(HttpClientRegistry<?> transports, GraphQLCodec codec, GraphQLClientConfiguration configuration, ServiceEndpoints endpoints) {
        this.transports = transports;
        this.codec = codec;
        this.configuration = configuration;
        this.endpoints = endpoints;
    }

    /**
     * Builds the client of an injection point of {@code @GraphQLClient}.
     *
     * @param metadata  the annotation metadata of the injection point
     * @param observers the client observers of the application
     * @return a client that nobody closes
     */
    GraphQLHttpClient forInjectionPoint(AnnotationMetadata metadata, Collection<ClientRequestObserver> observers) {
        HttpClient transport = transports.getClient(endpoints.transportMetadata(metadata));
        return assemble(transport, endpoints.httpPath(metadata), endpoints.serverPath(metadata), endpoints.failOnErrorStatus(metadata), observers, null);
    }

    /**
     * Builds the client of a key of the registry.
     *
     * @param key       the key
     * @param observers the client observers of the application
     * @param closed    tells whether the registry is closed, after which the client sends nothing
     * @return the client
     */
    GraphQLHttpClient forKey(ClientKey key, Collection<ClientRequestObserver> observers, BooleanSupplier closed) {
        endpoints.requireServiceUrls(key.target());
        HttpClient transport = transports.getClient(DEFAULT_VERSION, key.target(), null);
        return assemble(transport, key.endpoint(), endpoints.serverPath(key.target(), key.endpoint()), key.failOnErrorStatus(), observers, closed);
    }

    private GraphQLHttpClient assemble(HttpClient transport, String httpPath, String serverPath, boolean failOnErrorStatus,
                                       Collection<ClientRequestObserver> observers, @Nullable BooleanSupplier closed) {
        ClientRequestObserver[] snapshot = DefaultGraphQLHttpClient.snapshotObservers(observers);
        if (closed == null) {
            return GraphQLHttpClientFactory.create(transport, codec, httpPath, serverPath, configuration.sessionCookieLimits(), snapshot, Map.of(),
                    Clock.systemUTC(), failOnErrorStatus);
        }
        return new RegistryGraphQLHttpClient(transport, codec, httpPath, serverPath, configuration.sessionCookieLimits(), snapshot,
                failOnErrorStatus, closed);
    }
}
