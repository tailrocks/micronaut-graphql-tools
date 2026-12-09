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
package example.client

import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import kotlinx.coroutines.flow.Flow
import org.reactivestreams.Publisher

/**
 * The declarative client of subscriptions: each method opens one WebSocket connection for each subscription of its stream. The
 * processor checks the document against the client schema `ticks` (src/serdeTest/graphql/client/ticks) like the document of a
 * query.
 */
// tag::client[]
@GraphQLClient(id = "/", webSocketEndpoint = "/open-subscriptions", schema = "ticks")
interface TicksClient {

    @GraphQLOperation("subscription Ticks(\$count: Int) { ticks(count: \$count) }")
    fun ticks(count: Int): Publisher<Int>

    @GraphQLOperation("subscription Ticks(\$count: Int) { ticks(count: \$count) }")
    fun responses(count: Int): Publisher<GraphQLResponse<Int>>

    @GraphQLOperation("subscription Ticks(\$count: Int) { ticks(count: \$count) }")
    fun flow(count: Int): Flow<Int>
}
// end::client[]
