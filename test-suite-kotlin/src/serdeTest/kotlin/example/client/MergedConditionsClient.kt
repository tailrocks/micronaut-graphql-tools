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

import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation
import io.micronaut.serde.annotation.Serdeable

/**
 * The operations of the conditions of the client corpus: merged occurrences of a field under @include, and literal @skip and
 * @include directives. The processor checks the result of each method against its selection set and compiles it.
 */
@GraphQLClient("/", schema = "server")
interface MergedConditionsClient {

    /** A field that one occurrence selects only when a variable holds: a nullable target. */
    @Serdeable
    data class MergedBook(val title: String, val year: Int?)

    @Serdeable
    data class YearBook(val year: Int)

    @Serdeable
    data class IdYear(val id: String, val year: Int)

    @Serdeable
    data class IdOnly(val id: String)

    @GraphQLOperation("mergedConditions")
    suspend fun merged(showYear: Boolean): List<MergedBook>

    @GraphQLOperation("sharedConditions")
    suspend fun shared(showYear: Boolean): List<YearBook>

    @GraphQLOperation("conditionalParent")
    suspend fun conditionalParent(showBooks: Boolean): List<YearBook>?

    @GraphQLOperation("includeTrue")
    suspend fun includeTrue(): String

    @GraphQLOperation("skipFalse")
    suspend fun skipFalse(): String

    @GraphQLOperation("inlineIncludeTrue")
    suspend fun inlineIncludeTrue(): List<IdYear>

    @GraphQLOperation("spreadSkipFalse")
    suspend fun spreadSkipFalse(): List<IdYear>

    @GraphQLOperation("fieldNever")
    suspend fun fieldNever(): List<IdOnly>

    @GraphQLOperation("inlineNever")
    suspend fun inlineNever(): List<IdOnly>

    @GraphQLOperation("spreadNever")
    suspend fun spreadNever(): List<IdOnly>
}
