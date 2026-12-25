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
package io.micronaut.graphql.tools.client.subscription;

import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The injection points of the subscription specs.
 */
@Singleton
public class Clients {

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/subscriptions")
    public GraphQLWebSocketClient stub;

    @Inject
    @GraphQLClient(id = "stub", endpoint = "/graphql", webSocketEndpoint = "/subscriptions")
    public GraphQLWebSocketClient both;

    @Inject
    @GraphQLClient(id = "stub", endpoint = "/subscriptions")
    public GraphQLWebSocketClient endpointOnly;

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/legacy")
    public GraphQLWebSocketClient legacy;

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/plain")
    public GraphQLWebSocketClient plain;

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/missing")
    public GraphQLWebSocketClient missing;

    @Inject
    @GraphQLClient(id = "prefixed", webSocketEndpoint = "/subscriptions")
    public GraphQLWebSocketClient prefixed;

    @Inject
    @GraphQLClient("based")
    public GraphQLWebSocketClient basedDefault;

    @Inject
    @GraphQLClient(id = "based", endpoint = "stream/graphql")
    public GraphQLWebSocketClient basedEndpoint;

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/subscriptions")
    public GraphQLHttpClient stubHttp;

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/legacy")
    public GraphQLHttpClient legacyHttp;

    @Inject
    @GraphQLClient(id = "based", endpoint = "stream/graphql")
    public GraphQLHttpClient basedHttp;

    @Inject
    @GraphQLClient(id = "stub", webSocketEndpoint = "/subscriptions?tenant=a")
    public GraphQLHttpClient queriedHttp;
}
