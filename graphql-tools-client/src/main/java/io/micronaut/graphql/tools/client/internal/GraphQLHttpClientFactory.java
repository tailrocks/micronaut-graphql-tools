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

import io.micronaut.context.BeanProvider;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Prototype;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.internal.ws.SubscriptionTransports;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientRegistry;
import io.micronaut.inject.InjectionPoint;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Creates the {@link GraphQLHttpClient} of an injection point. The transport is the HTTP client that the registry returns for the
 * service of {@link GraphQLClient}, so discovery, load balancing, filters and TLS apply as for any Micronaut HTTP client. The request path is the endpoint, which Micronaut puts under the base
 * path of the service, {@code micronaut.http.services.<id>.path}, see {@link ServiceEndpoints}.
 */
@Internal
@Factory
final class GraphQLHttpClientFactory {

    @Prototype
    GraphQLHttpClient graphQLHttpClient(@Nullable InjectionPoint<?> injectionPoint, HttpClientRegistry<?> registry, GraphQLCodec codec,
                                        GraphQLClientConfiguration configuration, List<GraphQLClientObserver> observers,
                                        ServiceEndpoints endpoints, BeanProvider<SubscriptionTransports> transports) {
        AnnotationMetadata metadata = injectionPoint == null ? AnnotationMetadata.EMPTY_METADATA : injectionPoint.getAnnotationMetadata();
        if (!metadata.hasAnnotation(GraphQLClient.class)) {
            throw new ConfigurationException("A GraphQLHttpClient is injected with @GraphQLClient(\"<service id>\"), for example "
                    + "@Inject @GraphQLClient(\"books\") GraphQLHttpClient client");
        }
        return create(registry.getClient(endpoints.transportMetadata(metadata)), codec, endpoints.httpPath(metadata),
                endpoints.serverPath(metadata), configuration.sessionCookieLimits(),
                DefaultGraphQLHttpClient.snapshotObservers(observers), null, Map.of(), Clock.systemUTC(),
                endpoints.failOnErrorStatus(metadata), webSockets(transports, metadata));
    }

    /**
     * The WebSocket transport of the sessions of an injected client. The transport bean is looked up when a session asks for a WebSocket,
     * not when the client is created, so a client that never opens one creates no WebSocket transport, and a client without the Micronaut
     * WebSocket client on the class path loads none of its types.
     */
    private static SessionWebSockets webSockets(BeanProvider<SubscriptionTransports> transports, AnnotationMetadata metadata) {
        return handshake -> {
            if (!transports.isPresent()) {
                throw DefaultGraphQLSession.noWebSocketTransport();
            }
            return transports.get().sessions(metadata).bind(handshake);
        };
    }

    static DefaultGraphQLHttpClient create(HttpClient transport, GraphQLCodec codec, String endpoint, String path,
                                           CookieJar.Limits cookieLimits, GraphQLClientObserver[] observers,
                                           @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                                           Map<String, String> sessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                                           @Nullable SessionWebSockets webSockets) {
        return new DefaultGraphQLHttpClient(transport, codec, endpoint, path, cookieLimits, observers, clientWideRequest, sessionHeaders,
                sessionClock, failOnErrorStatus, webSockets);
    }

    static GraphQLHttpClient.Managed createManaged(HttpClient transport, GraphQLCodec codec, String endpoint, String path,
                                                   CookieJar.Limits cookieLimits, GraphQLClientObserver[] observers,
                                                   @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                                                   Map<String, String> sessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                                                   @Nullable HttpClient ownedTransport) {
        return new ManagedGraphQLHttpClient(transport, codec, endpoint, path, cookieLimits, observers, clientWideRequest, sessionHeaders,
                sessionClock, failOnErrorStatus, null, ownedTransport);
    }
}
