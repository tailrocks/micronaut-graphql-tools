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

import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;
import io.micronaut.http.annotation.Header;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

/**
 * A declarative client whose operation methods are subscriptions on the synthetic server.
 */
@GraphQLClient(id = "stub", webSocketEndpoint = "/subscriptions")
@Header(name = "X-Fixed", value = "fixed")
public interface TickClient {

    String DOCUMENT = "subscription Ticks($count: Int, $end: String, $label: String) { ticks }";

    @GraphQLOperation(DOCUMENT)
    @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "field")
    Publisher<Integer> field(Integer count, String end, String label);

    @GraphQLOperation(DOCUMENT)
    @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "data")
    Flux<Tick> data(Integer count, String end, String label);

    @GraphQLOperation(DOCUMENT)
    @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "data")
    Flux<GraphQLResponse<Tick>> responses(Integer count, String end, String label);

    @GraphQLOperation(DOCUMENT)
    @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "field")
    Publisher<Integer> withHeader(Integer count, String end, String label, @Header("X-Probe") String probe);

    @GraphQLOperation(DOCUMENT)
    @GraphQLOperationMetadata(document = DOCUMENT, operationName = "Ticks", operationType = "subscription", variables = {"count", "end", "label"}, payload = "field")
    @Header(name = "x-fixed", value = "method")
    Publisher<Integer> replacingHeader(Integer count, String end, String label, @Nullable @Header("X-FIXED") String fixed);
}
