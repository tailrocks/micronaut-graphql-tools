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

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * A programmatic client that closes only the transport it created, and sends nothing once it is closed.
 */
@Internal
final class ManagedGraphQLHttpClient extends DefaultGraphQLHttpClient implements GraphQLHttpClient.Managed {

    @Nullable
    private final HttpClient ownedTransport;
    private final AtomicBoolean closed = new AtomicBoolean();

    ManagedGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, CookieJar.Limits cookieLimits,
                             GraphQLClientObserver[] observers, @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                             Map<String, String> sessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                             @Nullable SessionWebSockets webSockets, @Nullable HttpClient ownedTransport) {
        super(transport, codec, endpoint, path, cookieLimits, observers, clientWideRequest, sessionHeaders, sessionClock, failOnErrorStatus,
                webSockets);
        this.ownedTransport = ownedTransport;
    }

    /**
     * Closes the transport that the builder created, if any, and refuses every later call. The refusal is this client's own: closing the
     * JDK transport of Micronaut is a no-op that leaves the {@code java.net.http.HttpClient} below it open, so the transport alone would
     * still send a call that comes after the close. A borrowed transport is never closed.
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && ownedTransport != null) {
            ownedTransport.close();
        }
    }

    @Override
    void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("The client is closed; a call after close() is not sent");
        }
    }
}
