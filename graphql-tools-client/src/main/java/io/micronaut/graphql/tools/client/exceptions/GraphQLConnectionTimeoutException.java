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

import java.time.Duration;

/**
 * The WebSocket handshake or the {@code connection_ack} of a subscription did not complete within the timeout. The client closed the
 * connection, or abandoned the handshake when it had not completed. A handshake that completes within one more timeout is closed with
 * the code 4408; one that is still pending after it is cancelled.
 *
 * @since 1.0.0
 */
public class GraphQLConnectionTimeoutException extends GraphQLSubscriptionException {

    /** The code of this exception. */
    public static final String CODE = "connection-ack-timeout";

    private static final long serialVersionUID = 1L;

    private final Duration timeout;

    /**
     * Creates an exception.
     *
     * @param timeout the time that the client waited
     */
    public GraphQLConnectionTimeoutException(Duration timeout) {
        super(CODE, "The server sent no connection_ack within " + timeout, NO_CLOSE_CODE, null, null);
        this.timeout = timeout;
    }

    /**
     * Returns the time that the client waited for the acknowledgement.
     *
     * @return the timeout
     */
    public Duration getTimeout() {
        return timeout;
    }
}
