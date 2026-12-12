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
package io.micronaut.graphql.tools.client.servicepath;

import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The clients of a service whose URL has a path, which cannot be created. They are a bean of their own so that the other clients of the
 * spec can be.
 */
@Singleton
public class BadClients {

    @Inject
    @GraphQLClient("bad")
    public GraphQLHttpClient http;

    @Inject
    @GraphQLClient("bad")
    public GraphQLWebSocketClient webSocket;
}
