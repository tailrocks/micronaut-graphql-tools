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
package example.client;

import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import org.reactivestreams.Publisher;

/**
 * The declarative client of subscriptions: each method opens one WebSocket connection for each subscription of its stream. The
 * processor checks the document against the client schema {@code ticks} (src/serdeTest/graphql/client/ticks) like the document of a
 * query.
 */
// tag::client[]
@GraphQLClient(id = "/", webSocketEndpoint = "/open-subscriptions", schema = "ticks")
public interface TicksClient {

    @GraphQLOperation("subscription Ticks($count: Int) { ticks(count: $count) }")
    Publisher<Integer> ticks(int count);

    @GraphQLOperation("subscription Ticks($count: Int) { ticks(count: $count) }")
    Publisher<GraphQLResponse<Integer>> responses(int count);
}
// end::client[]
