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
package io.micronaut.graphql.tools.client.exceptions;

import org.jspecify.annotations.Nullable;

/**
 * The server answered the WebSocket handshake with a subprotocol other than the one that the client offered, or with none. The
 * client speaks {@code graphql-transport-ws} only; a server that speaks the legacy {@code graphql-ws} subprotocol (the
 * {@code subscriptions-transport-ws} protocol) is not supported.
 *
 * @since 1.0.0
 */
public class GraphQLSubprotocolException extends GraphQLSubscriptionException {

    /** The code of this exception. */
    public static final String CODE = "subprotocol-mismatch";

    private static final long serialVersionUID = 1L;

    private final String offered;
    private final String negotiated;

    /**
     * Creates an exception.
     *
     * @param offered    the subprotocol that the client offered
     * @param negotiated the subprotocol that the server answered, or {@code null} when it answered none
     * @param cause      the cause, or {@code null}
     */
    public GraphQLSubprotocolException(String offered, @Nullable String negotiated, @Nullable Throwable cause) {
        super(CODE, "The client offered the subprotocol " + offered + " and the server negotiated "
                + (negotiated == null || negotiated.isEmpty() ? "none" : negotiated), NO_CLOSE_CODE, null, cause);
        this.offered = offered;
        this.negotiated = negotiated == null ? "" : negotiated;
    }

    /**
     * Returns the subprotocol that the client offered.
     *
     * @return the subprotocol
     */
    public String getOffered() {
        return offered;
    }

    /**
     * Returns the subprotocol that the server answered.
     *
     * @return the subprotocol, empty when the server answered none
     */
    public String getNegotiated() {
        return negotiated;
    }
}
