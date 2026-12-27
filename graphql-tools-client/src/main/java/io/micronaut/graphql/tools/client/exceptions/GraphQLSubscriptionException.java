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
 * A subscription failed below GraphQL: the server closed the WebSocket with an abnormal close code, the client closed it for a local
 * failure, or the protocol broke. {@link #getCloseCode()} is the close code received from the server or sent by the client in response
 * to a local failure, for example {@code 1008} for a local policy violation, and {@link #NO_CLOSE_CODE} when no close code is associated
 * with the failure.
 * Its subclasses name the failures that a caller tells apart: a rejected connection, an acknowledgement that never came and a server
 * that speaks another subprotocol.
 *
 * @since 1.0.0
 */
public class GraphQLSubscriptionException extends GraphQLClientException {

    /** The code of a connection that the server closed with a code that is not a normal end. */
    public static final String CODE = "subscription-closed";

    /** The value of {@link #getCloseCode()} when no close code is associated with the failure. */
    public static final int NO_CLOSE_CODE = -1;

    private static final long serialVersionUID = 1L;

    private final int closeCode;
    private final String closeReason;

    /**
     * Creates an exception for a close frame.
     *
     * @param message     the message, without the code
     * @param closeCode   the close code, or {@link #NO_CLOSE_CODE}
     * @param closeReason the reason of the close frame, or {@code null} when there is none
     */
    public GraphQLSubscriptionException(String message, int closeCode, @Nullable String closeReason) {
        this(CODE, message, closeCode, closeReason, null);
    }

    /**
     * Creates an exception.
     *
     * @param code        the code
     * @param message     the message, without the code
     * @param closeCode   the close code, or {@link #NO_CLOSE_CODE}
     * @param closeReason the reason of the close frame, or {@code null} when there is none
     * @param cause       the cause, or {@code null}
     */
    protected GraphQLSubscriptionException(String code, String message, int closeCode, @Nullable String closeReason, @Nullable Throwable cause) {
        super(code, message, cause);
        this.closeCode = closeCode;
        this.closeReason = closeReason == null ? "" : closeReason;
    }

    /**
     * Returns the close code of the WebSocket.
     *
     * @return the close code, or {@link #NO_CLOSE_CODE} when none is associated with the failure
     */
    public int getCloseCode() {
        return closeCode;
    }

    /**
     * Returns the reason of the close frame.
     *
     * @return the reason, empty when there is none
     */
    public String getCloseReason() {
        return closeReason;
    }
}
