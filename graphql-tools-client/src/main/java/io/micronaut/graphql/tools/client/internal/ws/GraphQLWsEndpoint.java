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

import io.micronaut.core.annotation.Internal;
import io.micronaut.http.HttpRequest;
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketSession;
import io.micronaut.websocket.annotation.ClientWebSocket;
import io.micronaut.websocket.annotation.OnClose;
import io.micronaut.websocket.annotation.OnError;
import io.micronaut.websocket.annotation.OnMessage;
import io.micronaut.websocket.annotation.OnOpen;

import java.util.ArrayDeque;

/**
 * The client endpoint of one connection with the {@code graphql-transport-ws} subprotocol. Micronaut creates one instance for each
 * connection. The instance keeps what happens before a listener is attached, so a server that closes the connection right after the
 * handshake is not missed.
 */
@Internal
@ClientWebSocket(subprotocol = GraphQLWsEndpoint.SUBPROTOCOL)
public abstract class GraphQLWsEndpoint implements AutoCloseable {

    /** The subprotocol of the endpoint. */
    public static final String SUBPROTOCOL = "graphql-transport-ws";

    /**
     * The largest message that is accepted from a server, in bytes: the default {@code max-content-length} of the HTTP client. Without
     * it Micronaut accepts 64 KiB.
     */
    static final int MAX_MESSAGE_BYTES = 10 * 1024 * 1024;

    private final Object lock = new Object();
    private final ArrayDeque<Object> early = new ArrayDeque<>();
    private WsListener listener;

    /**
     * Called when the handshake is complete. A handshake whose subscription has ended is closed here, since nothing else will.
     *
     * @param session the session
     * @param request the handshake request, which carries the state of the subscription
     */
    @OnOpen
    public void onOpen(WebSocketSession session, HttpRequest<?> request) {
        HandshakeAbandonment abandonment = request.getAttribute(HandshakeAbandonment.ATTRIBUTE, HandshakeAbandonment.class).orElse(null);
        if (abandonment != null && abandonment.opened(session)) {
            return;
        }
        dispatch(session);
    }

    /**
     * Called for a text message.
     *
     * @param message the text
     */
    @OnMessage(maxPayloadLength = MAX_MESSAGE_BYTES)
    public void onMessage(String message) {
        dispatch(message);
    }

    /**
     * Called when the connection closes.
     *
     * @param reason the close code and reason
     */
    @OnClose
    public void onClose(CloseReason reason) {
        dispatch(reason);
    }

    /**
     * Called when the connection fails.
     *
     * @param failure the failure
     */
    @OnError
    public void onError(Throwable failure) {
        dispatch(failure);
    }

    /**
     * Closes the connection.
     */
    @Override
    public abstract void close();

    /**
     * Attaches the listener that receives the events, those that already happened first.
     *
     * @param target the listener
     */
    void attach(WsListener target) {
        synchronized (lock) {
            listener = target;
            Object event;
            while ((event = early.poll()) != null) {
                deliver(target, event);
            }
        }
    }

    private void dispatch(Object event) {
        synchronized (lock) {
            if (listener == null) {
                early.add(event);
            } else {
                deliver(listener, event);
            }
        }
    }

    private static void deliver(WsListener target, Object event) {
        if (event instanceof String message) {
            target.onMessage(message);
        } else if (event instanceof WebSocketSession session) {
            target.onOpen(session);
        } else if (event instanceof CloseReason reason) {
            target.onClose(reason);
        } else {
            target.onError((Throwable) event);
        }
    }
}
