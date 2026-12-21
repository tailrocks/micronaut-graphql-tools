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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.http.MutableHttpRequest;

/**
 * What a session adds to the handshake request of a WebSocket subscription: its headers, and the cookies that match the path that the
 * handshake goes to.
 */
@Internal
@FunctionalInterface
public interface SessionHandshake {

    /**
     * Adds the headers and the cookie header of the session to the handshake request.
     *
     * @param http       the handshake request
     * @param serverPath the path of the handshake on the server, which the cookies are matched against
     */
    void apply(MutableHttpRequest<?> http, String serverPath);
}
