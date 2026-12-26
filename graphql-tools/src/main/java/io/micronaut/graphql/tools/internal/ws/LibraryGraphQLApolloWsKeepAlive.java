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
package io.micronaut.graphql.tools.internal.ws;

import io.micronaut.configuration.graphql.GraphQLConfiguration;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsConfiguration;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsKeepAlive;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse.ServerType;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.StringUtils;
import io.micronaut.scheduling.annotation.Scheduled;
import io.micronaut.websocket.WebSocketBroadcaster;
import jakarta.inject.Singleton;

/**
 * Sends the {@code ka} message of the deprecated Apollo protocol to every connection that has completed
 * {@code connection_init}. It replaces the sender of {@code micronaut-graphql}, which knows only the connections of that library's
 * controller. It needs the {@link WebSocketBroadcaster} that only a server provides, so it is a bean only while the
 * Apollo support is on ({@code graphql.graphql-apollo-ws.enabled}) and its keep-alive is on
 * ({@code graphql.graphql-apollo-ws.keep-alive-enabled}, default {@code true}).
 *
 * <p><b>Audience.</b> Internal. Not part of the API; do not import it. Key types: LibraryGraphQLApolloWsKeepAlive.</p>
 */
@Internal
@Singleton
@Requires(property = GraphQLApolloWsConfiguration.ENABLED_CONFIG, value = StringUtils.TRUE, defaultValue = StringUtils.FALSE)
@Requires(property = GraphQLConfiguration.PREFIX + "." + GraphQLApolloWsConfiguration.KEEP_ALIVE_ENABLED_CONFIG, value = StringUtils.TRUE,
        defaultValue = StringUtils.TRUE)
@Replaces(GraphQLApolloWsKeepAlive.class)
public class LibraryGraphQLApolloWsKeepAlive {

    private final WebSocketBroadcaster broadcaster;
    private final String message;

    /**
     * @param broadcaster the broadcaster of the server
     * @param serializer  writes the message, as {@code micronaut-graphql} did
     */
    public LibraryGraphQLApolloWsKeepAlive(WebSocketBroadcaster broadcaster, GraphQLJsonSerializer serializer) {
        this.broadcaster = broadcaster;
        this.message = serializer.serialize(new GraphQLApolloWsResponse(ServerType.GQL_CONNECTION_KEEP_ALIVE));
    }

    /**
     * Sends {@code ka} to the active connections, without waiting for the writes: a client that does not read must not hold up the
     * {@code ka} of the others, nor the scheduler. A connection that cannot take a message is left out, so that none piles up for it.
     */
    @Scheduled(fixedDelay = "${" + GraphQLConfiguration.PREFIX + "." + GraphQLApolloWsConfiguration.KEEP_ALIVE_INTERVAL_CONFIG + ":"
            + GraphQLApolloWsConfiguration.DEFAULT_KEEP_ALIVE_INTERVAL + "}")
    public void keepAliveSender() {
        broadcaster.broadcastAsync(message, session -> session.isWritable() && session.get(WsSessionState.KEY, WsSessionState.class)
                .map(WsSessionState::keepAlive).orElse(false));
    }
}
