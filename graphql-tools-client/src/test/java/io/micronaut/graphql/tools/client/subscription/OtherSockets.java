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
package io.micronaut.graphql.tools.client.subscription;

import io.micronaut.websocket.WebSocketSession;
import io.micronaut.websocket.annotation.OnMessage;
import io.micronaut.websocket.annotation.ServerWebSocket;

/**
 * Servers that speak another subprotocol, and none.
 */
public final class OtherSockets {

    private OtherSockets() {
    }

    /** A WebSocket endpoint on a legacy path that negotiates the graphql-ws subprotocol. */
    @ServerWebSocket(value = "/legacy", subprotocols = "graphql-ws")
    public static class Legacy {
        @OnMessage
        public void onMessage(String message, WebSocketSession session) {
        }
    }

    /** A WebSocket endpoint on a plain path without a subprotocol. */
    @ServerWebSocket("/plain")
    public static class Plain {
        @OnMessage
        public void onMessage(String message, WebSocketSession session) {
        }
    }

    /** A WebSocket endpoint on a prefixed path that negotiates graphql-transport-ws. */
    @ServerWebSocket(value = "/api/subscriptions", subprotocols = "graphql-transport-ws")
    public static class Prefixed extends StubSocket {
        public Prefixed(io.micronaut.serde.ObjectMapper mapper) {
            super(mapper);
        }
    }

    /** A WebSocket endpoint under the path of a service URL, at the default endpoint of a client. */
    @ServerWebSocket(value = "/ws-base/graphql", subprotocols = "graphql-transport-ws")
    public static class PrefixedDefault extends StubSocket {
        public PrefixedDefault(io.micronaut.serde.ObjectMapper mapper) {
            super(mapper);
        }
    }

    /** A WebSocket endpoint under the path of a service URL, at the {@code endpoint} of a client. */
    @ServerWebSocket(value = "/ws-base/stream/graphql", subprotocols = "graphql-transport-ws")
    public static class PrefixedEndpoint extends StubSocket {
        public PrefixedEndpoint(io.micronaut.serde.ObjectMapper mapper) {
            super(mapper);
        }
    }
}
