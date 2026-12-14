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
 * A handshake that stays pending after it was abandoned is aborted by {@link #expire()}, which settles the state in the same step, so a
 * session that opens at that moment is still closed with the reason of the abandonment.
 */
@Internal
final class HandshakeAbandonment {

    /** The name of the handshake request attribute that holds the state. */
    static final String ATTRIBUTE = HandshakeAbandonment.class.getName();

    // null: no session yet; a WebSocketSession: opened and not yet claimed; Abandoned or Settled: see the records
    private final AtomicReference<Object> state = new AtomicReference<>();

    /**
     * Called by the endpoint when Micronaut opens the session.
     *
     * @param session the opened session
     * @return whether the handshake was abandoned before, in which case the session has been closed
     */
    boolean opened(WebSocketSession session) {
        for (;;) {
            Object previous = state.get();
            if (previous == null) {
                if (state.compareAndSet(null, session)) {
                    return false;
                }
            } else if (previous instanceof Abandoned abandoned) {
                if (state.compareAndSet(previous, new Settled(abandoned.reason()))) {
                    close(session, abandoned.reason());
                    return true;
                }
            } else if (previous instanceof Settled settled) {
                close(session, settled.reason());
                return true;
            } else {
                return false;
            }
        }
    }

    /**
     * Called by the connection when it ends the subscription before the handshake completed. The first reason wins.
     *
     * @param reason the close code and reason for a session that opens later or has opened already
     * @return whether the handshake is still pending: no session has opened, so the caller bounds the wait
     */
    boolean abandon(CloseReason reason) {
        for (;;) {
            Object previous = state.get();
            if (previous == null) {
                if (state.compareAndSet(null, new Abandoned(reason))) {
                    return true;
                }
            } else if (previous instanceof WebSocketSession session) {
                if (state.compareAndSet(previous, new Settled(reason))) {
                    close(session, reason);
                    return false;
                }
            } else {
                return false;
            }
        }
    }

    /**
     * Called by the connection when an abandoned handshake is still pending at the end of the grace period.
     *
     * @return whether the handshake is still pending, in which case the caller aborts it: no session has opened, so no close code can be
     *         seen by the server. A session that opens afterwards is still closed with the reason of the abandonment.
     */
    boolean expire() {
        Object previous = state.get();
        return previous instanceof Abandoned abandoned && state.compareAndSet(previous, new Settled(abandoned.reason()));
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

    /**
     * Abandoned while no session existed: a session that opens later is closed with the reason.
     *
     * @param reason the close code and reason
     */
    private record Abandoned(CloseReason reason) {
    }

    /**
     * Abandoned, and the pending handshake was aborted or a session was handed over: a session that still opens is closed with the reason.
     *
     * @param reason the close code and reason
     */
    private record Settled(CloseReason reason) {
    }
}
