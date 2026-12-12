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

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;

/**
 * Declarative clients of the services of the service URL path spec, which differ in the path of the service URL and in the endpoint.
 */
public interface ShopClients {

    /** The service URL has no path; the endpoint is the default one. */
    @GraphQLClient("plain")
    interface PlainDefault {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service URL has no path. */
    @GraphQLClient(id = "plain", endpoint = "/admin/api/graphql.json")
    interface PlainEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service URL has the path {@code /shops/foo}; the endpoint is the default one. */
    @GraphQLClient("shop")
    interface ShopDefault {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service URL has the path {@code /shops/foo}. */
    @GraphQLClient(id = "shop", endpoint = "/admin/api/graphql.json")
    interface ShopEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service URL has the path {@code /shops/foo}; the endpoint has no leading slash. */
    @GraphQLClient(id = "shop", endpoint = "admin/api/graphql.json")
    interface ShopRelativeEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service URL has the path {@code /shops/foo/}. */
    @GraphQLClient(id = "slash", endpoint = "/admin/api/graphql.json")
    interface SlashEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }
}
