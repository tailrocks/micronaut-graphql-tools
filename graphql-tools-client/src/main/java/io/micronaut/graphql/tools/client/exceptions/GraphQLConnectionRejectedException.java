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
 * The server rejected the connection: it closed the WebSocket with the close code {@value #CLOSE_CODE} (forbidden), for example
 * because the {@code connection_init} payload did not authenticate the client.
 *
 * @since 1.0.0
 */
public class GraphQLConnectionRejectedException extends GraphQLSubscriptionException {

    /** The code of this exception. */
    public static final String CODE = "connection-rejected";

    /** The close code of a rejection. */
    public static final int CLOSE_CODE = 4403;

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception.
     *
     * @param closeReason the reason of the close frame, or {@code null} when there is none
     */
    public GraphQLConnectionRejectedException(@Nullable String closeReason) {
        super(CODE, "The server rejected the connection with the close code " + CLOSE_CODE
                + (closeReason == null || closeReason.isEmpty() ? "" : ": " + closeReason), CLOSE_CODE, closeReason, null);
    }
}
