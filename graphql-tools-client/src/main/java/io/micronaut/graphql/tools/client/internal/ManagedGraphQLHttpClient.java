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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.HttpClient;
import io.micronaut.serde.ObjectMapper;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * A programmatic client that closes only the transport and the mapper it created, and sends nothing once it is closed.
 */
@Internal
final class ManagedGraphQLHttpClient extends DefaultGraphQLHttpClient implements GraphQLHttpClient.Managed {

    @Nullable
    private final HttpClient ownedTransport;
    @Nullable
    private final ObjectMapper.CloseableObjectMapper ownedMapper;
    private final AtomicBoolean closed = new AtomicBoolean();

    ManagedGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, CookieJar.Limits cookieLimits,
                             GraphQLClientObserver[] observers, @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                             Map<String, String> sessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                             @Nullable HttpClient ownedTransport, @Nullable ObjectMapper.CloseableObjectMapper ownedMapper) {
        // a client from the builder has no WebSocket transport: its sessions refuse webSocket()
        super(transport, codec, endpoint, path, cookieLimits, observers, clientWideRequest, sessionHeaders, sessionClock, failOnErrorStatus,
                null);
        this.ownedTransport = ownedTransport;
        this.ownedMapper = ownedMapper;
    }

    /**
     * Closes the transport and the mapper that the builder created, if any (the transport first, then the mapper that it used), and
     * refuses every later call. A failure of the transport does not keep the mapper open; when both fail, the exception of the transport is
     * thrown and the one of the mapper is added to it as suppressed. The refusal is this client's own: closing the
     * JDK transport of Micronaut is a no-op that leaves the {@code java.net.http.HttpClient} below it open, so the transport alone would
     * still send a call that comes after the close. A borrowed transport and a mapper that the caller gave are never closed.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        Throwable failure = null;
        try {
            if (ownedTransport != null) {
                ownedTransport.close();
            }
        } catch (RuntimeException | Error e) {
            failure = e;
        }
        try {
            if (ownedMapper != null) {
                ownedMapper.close();
            }
        } catch (RuntimeException | Error e) {
            if (failure == null) {
                failure = e;
            } else {
                failure.addSuppressed(e);
            }
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    @Override
    void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("The client is closed; a call after close() is not sent");
        }
    }
}
