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
import io.micronaut.core.version.VersionUtils;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import jakarta.inject.Singleton;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounds the sockets of handshakes that were given up and cannot be aborted. From Micronaut core 5.3 the cancel of a pending connect closes
 * its socket, and nothing is counted. Core 5.2 ignores that cancel once the TCP connection stands, so the socket of a server that never
 * answers stays open until the server closes it. Such handshakes are counted for each endpoint until they end, and while an endpoint has
 * {@value #LIMIT} of them a new subscription to it fails without opening another socket.
 */
@Internal
@Singleton
final class AbandonedHandshakes {

    /** The number of handshakes of one endpoint that may be given up and still open. */
    static final int LIMIT = 16;

    /** Whether the cancel of a pending connect closes its socket, so that a handshake that was given up needs no count. */
    static final boolean CANCEL_CLOSES_THE_CONNECT = VersionUtils.isAtLeastMicronautVersion("5.3.0");

    private final Map<String, Integer> open = new ConcurrentHashMap<>();

    /**
     * @param name what an error calls the endpoint; endpoints of the same name share one count
     * @return the count of one endpoint
     */
    Endpoint endpoint(String name) {
        return new Endpoint(name);
    }

    /** The count of the handshakes of one endpoint that were given up and are still open. */
    final class Endpoint {

        private final String name;

        private Endpoint(String name) {
            this.name = name;
        }

        /**
         * Counts a handshake that was given up and is still open.
         *
         * @return what the caller runs, once, when the handshake ends
         */
        Runnable add() {
            open.merge(name, 1, Integer::sum);
            return () -> open.computeIfPresent(name, (key, count) -> count == 1 ? null : count - 1);
        }

        /**
         * @return why a new subscription must not open a socket, or {@code null} when it may
         */
        @Nullable GraphQLTransportException refusal() {
            int count = open.getOrDefault(name, 0);
            if (count < LIMIT) {
                return null;
            }
            return new GraphQLTransportException("No WebSocket is opened to " + name + ": " + count + " handshakes to it were given up "
                    + "and are still open, because the server never answered them and Micronaut core 5.2 cannot abort them",
                    GraphQLTransportException.NO_STATUS, null, false, null);
        }
    }
}
