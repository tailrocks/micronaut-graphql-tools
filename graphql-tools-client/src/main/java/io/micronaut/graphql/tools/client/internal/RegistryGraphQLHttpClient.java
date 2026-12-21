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
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.client.HttpClient;

import java.time.Clock;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * A client of the registry. It sends nothing once the application context that owns the registry is closed.
 */
@Internal
final class RegistryGraphQLHttpClient extends DefaultGraphQLHttpClient {

    private final BooleanSupplier closed;

    RegistryGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, CookieJar.Limits cookieLimits,
                              GraphQLClientObserver[] observers, boolean failOnErrorStatus, BooleanSupplier closed) {
        super(transport, codec, endpoint, path, cookieLimits, observers, null, Map.of(), Clock.systemUTC(), failOnErrorStatus, null);
        this.closed = closed;
    }

    @Override
    void requireOpen() {
        if (closed.getAsBoolean()) {
            throw new IllegalStateException(DefaultGraphQLHttpClients.CLOSED_CALL);
        }
    }
}
