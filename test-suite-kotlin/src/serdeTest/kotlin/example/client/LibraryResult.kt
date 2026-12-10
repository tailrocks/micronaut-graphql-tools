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

import io.micronaut.graphql.tools.client.GraphQLError

/**
 * The response class of the application: what its callers read where the old code read a response and its execution context.
 */
// tag::result[]
class LibraryResult<D>(
    val data: D?,
    /** The errors of the response, `null` when there is none. */
    val errors: List<GraphQLError>?,
    /** The status of the reply, read from `httpResponse()`. */
    val status: Int,
    /** A header of the reply, read from `httpResponse()`. */
    val contentType: String?
) {
    fun hasErrors(): Boolean = errors != null
}
// end::result[]
