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
package io.micronaut.graphql.tools.client.call;

import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Clients whose endpoint has a query string or a fragment.
 */
@Singleton
public class QueriedClients {

    @Inject
    @GraphQLClient(id = "queried", endpoint = "/graphql?tenant=a")
    public GraphQLHttpClient plain;

    @Inject
    @GraphQLClient(id = "queried", endpoint = "/api/graphql?next=/x/y")
    public GraphQLHttpClient slashed;

    @Inject
    @GraphQLClient(id = "queried", endpoint = "/api/graphql#part/one")
    public GraphQLHttpClient fragmented;
}
