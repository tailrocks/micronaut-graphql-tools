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
package io.micronaut.graphql.tools.client.internal.ws;

import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration;
import io.micronaut.graphql.tools.client.internal.ServiceEndpoints;
import io.micronaut.graphql.tools.client.internal.SessionWebSockets;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.websocket.WebSocketClientRegistry;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/**
 * Makes the subscription transport of a declarative client method, from the {@code @GraphQLClient} metadata of its interface. It exists
 * only with the Micronaut WebSocket client on the class path and a WebSocket client registry bean (the Netty HTTP client provides it; the
 * JDK HTTP client does not), so the introduction advice asks for it as an optional bean.
 */
@Internal
@Singleton
@Requires(classes = WebSocketClientRegistry.class, beans = WebSocketClientRegistry.class)
public final class SubscriptionTransports {

    private final WebSocketClientRegistry<?> registry;
    private final GraphQLCodec codec;
    private final TaskScheduler scheduler;
    private final GraphQLClientConfiguration.Subscriptions subscriptions;
    private final ServiceEndpoints endpoints;
    private final AbandonedHandshakes abandoned;

    SubscriptionTransports(WebSocketClientRegistry<?> registry, GraphQLCodec codec, @Named(TaskExecutors.SCHEDULED) TaskScheduler scheduler,
                           GraphQLClientConfiguration.Subscriptions subscriptions, ServiceEndpoints endpoints, AbandonedHandshakes abandoned) {
        this.abandoned = abandoned;
        this.endpoints = endpoints;
        this.registry = registry;
        this.codec = codec;
        this.scheduler = scheduler;
        this.subscriptions = subscriptions;
    }

    /**
     * @param metadata the annotation metadata of the client interface, which carries {@code @GraphQLClient}
     * @return a client that opens one connection for each subscription, on the service and the WebSocket endpoint of the interface
     */
    public DefaultGraphQLWebSocketClient create(AnnotationMetadata metadata) {
        return new DefaultGraphQLWebSocketClient(registry.getWebSocketClient(endpoints.transportMetadata(metadata)), codec,
                scheduler, subscriptions.getConnectionAckTimeout(), endpoints.readIdleTimeout(metadata), subscriptions.getMaxPendingResults(),
                endpoints.webSocketPath(metadata), abandoned, metadata.stringValue(GraphQLClient.class).orElse(null));
    }

    /**
     * Makes the WebSocket transport that the sessions of an HTTP client open subscriptions with.
     *
     * @param metadata the annotation metadata of the client interface or injection point, which carries {@code @GraphQLClient}
     * @return the WebSocket transport that the sessions of the HTTP client of the same metadata open subscriptions with. The transport is
     *         looked up when a session asks for it, so a client that never opens a WebSocket resolves none.
     */
    public SessionWebSockets sessions(AnnotationMetadata metadata) {
        return handshake -> create(metadata).bound(endpoints.serverWebSocketPath(metadata), handshake);
    }
}
