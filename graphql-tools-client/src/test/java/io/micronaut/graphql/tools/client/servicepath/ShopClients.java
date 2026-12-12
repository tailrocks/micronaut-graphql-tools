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
 * Declarative clients of the services of the service path spec, which differ in the {@code path} of the service and in the endpoint.
 */
public interface ShopClients {

    /** The service URL has no path and the service has no {@code path}; the endpoint is the default one. */
    @GraphQLClient("plain")
    interface PlainDefault {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service has no {@code path}. */
    @GraphQLClient(id = "plain", endpoint = "/admin/api/2026-07/graphql.json")
    interface PlainEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service {@code path} is {@code /shops/acme}; the endpoint is the default one. */
    @GraphQLClient("shop")
    interface ShopDefault {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service {@code path} is {@code /shops/acme}. */
    @GraphQLClient(id = "shop", endpoint = "/admin/api/2026-07/graphql.json")
    interface ShopEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service {@code path} is {@code /shops/acme}; the endpoint has no leading slash. */
    @GraphQLClient(id = "shop", endpoint = "admin/api/2026-07/graphql.json")
    interface ShopRelativeEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The service {@code path} is {@code /shops/acme/}. */
    @GraphQLClient(id = "slash", endpoint = "/admin/api/2026-07/graphql.json")
    interface SlashEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The id is a URL with a path. */
    @GraphQLClient("${service-path.literal}")
    interface LiteralDefault {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The URL of the service has a path that is percent-encoded. */
    @GraphQLClient(id = "encoded", endpoint = "/admin/api/2026-07/graphql.json")
    interface EncodedEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }

    /** The URL of the service has a path. */
    @GraphQLClient(id = "bad", endpoint = "/admin/api/2026-07/graphql.json")
    interface BadEndpoint {

        @GraphQLOperation("query A { a }")
        @GraphQLOperationMetadata(document = "query A { a }", operationName = "A", payload = "field")
        Integer data();
    }
}
