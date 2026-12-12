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

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;
import org.reactivestreams.Publisher;

/**
 * Declarative subscription clients of the service whose {@code path} is {@code /ws-base/}, for the default endpoint and for an endpoint
 * of the annotation.
 */
public interface BasedTicks {

    String DOCUMENT = "subscription Ticks($count: Int, $end: String, $label: String) { ticks }";

    /** The WebSocket endpoint is the default one, under the path of the service. */
    @GraphQLClient("based")
    interface Default {

        @GraphQLOperation(DOCUMENT)
        @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "field")
        Publisher<Integer> field(Integer count, String end, String label);
    }

    /** The WebSocket endpoint is the endpoint of the annotation, under the path of the service. */
    @GraphQLClient(id = "based", endpoint = "stream/graphql")
    interface Endpoint {

        @GraphQLOperation(DOCUMENT)
        @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "field")
        Publisher<Integer> field(Integer count, String end, String label);
    }
}
