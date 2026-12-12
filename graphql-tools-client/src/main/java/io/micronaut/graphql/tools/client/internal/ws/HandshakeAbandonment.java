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
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketSession;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Tells the endpoint of a handshake that its subscription ended before the handshake completed. The connection creates it before the
 * connect and attaches it to the handshake request, so the endpoint can reach it even when no subscriber receives the endpoint any more.
 * The state is one atomic reference: the endpoint records the session when Micronaut opens it, and the connection, when it abandons the
 * handshake, takes that session and closes it. Whichever comes second closes the session, so it is closed once, and no lock covers I/O.
 */
@Internal
final class HandshakeAbandonment {

    /** The name of the handshake request attribute that holds the state. */
    static final String ATTRIBUTE = HandshakeAbandonment.class.getName();

    // null: no session yet; a WebSocketSession: opened and not yet claimed; a CloseReason: abandoned
    private final AtomicReference<Object> state = new AtomicReference<>();

    /**
     * Called by the endpoint when Micronaut opens the session.
     *
     * @param session the opened session
     * @return whether the handshake was abandoned before, in which case the session has been closed
     */
    boolean opened(WebSocketSession session) {
        Object previous = state.compareAndExchange(null, session);
        if (previous instanceof CloseReason reason) {
            close(session, reason);
            return true;
        }
        return false;
    }

    /**
     * Called by the connection when it ends the subscription before the handshake completed.
     *
     * @param reason the close code and reason for a session that opens later or has opened already
     */
    void abandon(CloseReason reason) {
        Object previous = state.getAndSet(reason);
        if (previous instanceof WebSocketSession session) {
            close(session, reason);
        }
    }

    private static void close(WebSocketSession session, CloseReason reason) {
        if (session.isOpen()) {
            try {
                session.close(reason);
            } catch (RuntimeException e) {
                // the connection is gone already
            }
        }
    }
}
