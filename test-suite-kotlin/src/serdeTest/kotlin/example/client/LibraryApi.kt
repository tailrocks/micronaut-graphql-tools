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

import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException

/**
 * A wrapper that the application owns: it holds one session for a tenant, so the header goes on every call and the cookies that the
 * service sets are kept, and it turns a response with errors into an exception of the application.
 */
// tag::wrapper[]
class LibraryApi(client: GraphQLHttpClient, tenant: String, seededCookies: List<GraphQLSession.Cookie> = listOf()) {

    private val session: GraphQLSession = client.newSession(mapOf("X-Tenant" to tenant), seededCookies)

    /** Runs an operation of any style and returns the response class of the application. */
    fun <V, D> execute(operation: OperationDescriptor<V, D>): LibraryResult<D> {
        try {
            val response = session.executeBlocking(operation)
            return LibraryResult(
                response.data, response.errors, response.httpResponse()!!.code(),
                response.httpResponse()!!.headers.get("Content-Type")
            )
        } catch (e: GraphQLTransportException) {
            throw LibraryApiException(e.status, "The service answered ${e.status}", e)
        }
    }

    fun <V, D> call(operation: OperationDescriptor<V, D>): D {
        val result = execute(operation)
        if (result.hasErrors()) {
            throw LibraryApiException(result.status, result.errors!!, result.data)
        }
        @Suppress("UNCHECKED_CAST")
        return result.data as D
    }

    fun cookies(): List<GraphQLSession.Cookie> = session.cookies

    fun signOut() = session.clearCookies()
}
// end::wrapper[]
