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
package example.tck

import graphql.ExecutionInput
import graphql.GraphQLError
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import jakarta.inject.Singleton
import java.util.Locale

// The fixtures of the TCK scenario `errors-customizer-request`: a GraphQLErrorsCustomizer that overrides the form with the request
// redacts the errors of an operation without a principal, and writes the operation name, the locale and the transport that it received. A GraphQLExecutionInputContributor sets the locale from the Accept-Language header.

@Requires(property = "tck.scenario", value = "errors-customizer-request")
// tag::request-customizer[]
@Singleton
class AnonymousRedactor : GraphQLErrorsCustomizer {
    override fun customize(errors: List<GraphQLError>): List<GraphQLError> = errors

    override fun customize(errors: List<GraphQLError>, request: GraphQLExecutionRequest): List<GraphQLError> {
        val http = request.httpRequest
        if (http != null && http.userPrincipal.isPresent) {
            return errors
        }
        val operation = request.executionInput.operationName
        val locale = request.executionInput.locale
        val extensions = mapOf("transport" to request.transport.name, "locale" to locale.toLanguageTag())
        return errors.map { error ->
            MappedError("The operation $operation failed.", error.path ?: emptyList(), error.locations?.firstOrNull(), extensions)
        }
    }
}
// end::request-customizer[]

@Singleton
@Requires(property = "tck.scenario", value = "errors-customizer-request")
class LocaleFromHeader : GraphQLExecutionInputContributor {
    override fun contribute(input: ExecutionInput, request: GraphQLExecutionRequest): ExecutionInput {
        val tag = request.httpRequest?.headers?.get("Accept-Language") ?: return input
        return input.transform { it.locale(Locale.forLanguageTag(tag)) }
    }
}

@Singleton
@GraphQLRootResolver
@Requires(property = "tck.scenario", value = "errors-customizer-request")
class ErrorsCustomizerRequestQueries {

    fun erBoom(): String? = throw IllegalStateException("secret detail")

    fun erOther(): String = "other"
}
