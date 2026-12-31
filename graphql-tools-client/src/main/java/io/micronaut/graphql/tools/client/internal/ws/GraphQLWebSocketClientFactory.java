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

import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Prototype;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.internal.GraphQLClientConfiguration;
import io.micronaut.graphql.tools.client.internal.ServiceEndpoints;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.inject.InjectionPoint;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.websocket.WebSocketClientRegistry;
import jakarta.inject.Named;
import org.jspecify.annotations.Nullable;

/**
 * Creates the {@link GraphQLWebSocketClient} of an injection point. The transport is the WebSocket client that the registry returns for
 * the service of {@link GraphQLClient}, so discovery, load balancing, filters and TLS apply as for any Micronaut HTTP client. It exists
 * only with the Micronaut WebSocket client on the class path and with the Netty HTTP client, whose registry makes WebSocket clients.
 */
@Internal
@Factory
@Requires(classes = WebSocketClientRegistry.class)
final class GraphQLWebSocketClientFactory {

    @Prototype
    GraphQLWebSocketClient graphQLWebSocketClient(@Nullable InjectionPoint<?> injectionPoint, WebSocketClientRegistry<?> registry, GraphQLCodec codec,
                                                  @Named(TaskExecutors.SCHEDULED) TaskScheduler scheduler,
                                                  GraphQLClientConfiguration.Subscriptions subscriptions,
                                                  ServiceEndpoints endpoints,
                                                  AbandonedHandshakes abandoned) {
        AnnotationMetadata metadata = injectionPoint == null ? AnnotationMetadata.EMPTY_METADATA : injectionPoint.getAnnotationMetadata();
        if (!metadata.hasAnnotation(GraphQLClient.class)) {
            throw new ConfigurationException("A GraphQLWebSocketClient is injected with @GraphQLClient(\"<service id>\"), for example "
                    + "@Inject @GraphQLClient(\"books\") GraphQLWebSocketClient client");
        }
        return new DefaultGraphQLWebSocketClient(registry.getWebSocketClient(endpoints.transportMetadata(metadata)), codec, scheduler,
                subscriptions.getConnectionAckTimeout(), endpoints.readIdleTimeout(metadata), subscriptions.getMaxPendingResults(),
                endpoints.webSocketPath(metadata), abandoned, metadata.stringValue(GraphQLClient.class).orElse(null));
    }
}
