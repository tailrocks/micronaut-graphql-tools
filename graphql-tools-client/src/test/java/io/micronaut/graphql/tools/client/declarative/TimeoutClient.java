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
package io.micronaut.graphql.tools.client.declarative;

import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.internal.GraphQLOperationMetadata;
import org.reactivestreams.Publisher;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Operations with a deadline, against a server that holds every request until the test releases it.
 */
@GraphQLClient(id = "hold", endpoint = "/hold")
public interface TimeoutClient {

    String QUERY = "query Held { a }";

    @GraphQLOperation(value = QUERY, timeout = "200ms")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> blocking();

    @GraphQLOperation(value = QUERY, timeout = "200ms")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    CompletableFuture<Map<String, Object>> future();

    @GraphQLOperation(value = QUERY, timeout = "200ms")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Publisher<Map<String, Object>> publisher();

    @GraphQLOperation(value = QUERY, timeout = "PT0.2S")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> isoDuration();

    @GraphQLOperation(value = QUERY, timeout = "${test.deadline.held:200ms}")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> placeholder();

    @GraphQLOperation(value = QUERY, timeout = "30s")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> generous();

    @GraphQLOperation(QUERY)
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> unbounded();

    @GraphQLOperation(value = QUERY, timeout = "soon")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> notADuration();

    @GraphQLOperation(value = QUERY, timeout = "-1s")
    @GraphQLOperationMetadata(document = QUERY, operationName = "Held", payload = "data")
    Map<String, Object> negative();

    @GraphQLOperation(value = "subscription Ticks { tick }", timeout = "5s")
    @GraphQLOperationMetadata(document = "subscription Ticks { tick }", operationName = "Ticks", operationType = "subscription", payload = "field")
    Publisher<Integer> subscription();
}
