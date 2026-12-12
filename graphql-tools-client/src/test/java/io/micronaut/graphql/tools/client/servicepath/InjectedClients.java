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
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * The injected clients of the service path spec.
 */
@Singleton
public class InjectedClients {

    @Inject
    @GraphQLClient("plain")
    public GraphQLHttpClient plainDefault;

    @Inject
    @GraphQLClient(id = "plain", endpoint = "/admin/api/2026-07/graphql.json")
    public GraphQLHttpClient plainEndpoint;

    @Inject
    @GraphQLClient("shop")
    public GraphQLHttpClient shopDefault;

    @Inject
    @GraphQLClient(id = "shop", endpoint = "/admin/api/2026-07/graphql.json")
    public GraphQLHttpClient shopEndpoint;

    @Inject
    @GraphQLClient(id = "shop", endpoint = "admin/api/2026-07/graphql.json")
    public GraphQLHttpClient shopRelativeEndpoint;

    @Inject
    @GraphQLClient("slash")
    public GraphQLHttpClient slashDefault;

    @Inject
    @GraphQLClient(id = "slash", endpoint = "/admin/api/2026-07/graphql.json")
    public GraphQLHttpClient slashEndpoint;

    @Inject
    @GraphQLClient(id = "slash", endpoint = "admin/api/2026-07/graphql.json")
    public GraphQLHttpClient slashRelativeEndpoint;

    @Inject
    @GraphQLClient("${service-path.literal}")
    public GraphQLHttpClient literalDefault;
}
