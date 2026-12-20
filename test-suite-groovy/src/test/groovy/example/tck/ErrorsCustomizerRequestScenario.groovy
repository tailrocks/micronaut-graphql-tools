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
import graphql.GraphqlErrorBuilder
import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.http.HttpRequest
import jakarta.inject.Singleton

// The fixtures of the TCK scenario `errors-customizer-request`: a GraphQLErrorsCustomizer that overrides the form with the request
// redacts the errors of an operation without a principal, and writes the operation name, the locale and the transport that it received. A GraphQLExecutionInputContributor sets the locale from the Accept-Language header.

@CompileStatic
@Requires(property = 'tck.scenario', value = 'errors-customizer-request')
// tag::request-customizer[]
@Singleton
class AnonymousRedactor implements GraphQLErrorsCustomizer {
    @Override
    List<GraphQLError> customize(List<GraphQLError> errors) {
        errors
    }

    @Override
    List<GraphQLError> customize(List<GraphQLError> errors, GraphQLExecutionRequest request) {
        HttpRequest<?> http = request.httpRequest
        if (http != null && http.userPrincipal.isPresent()) {
            return errors
        }
        String operation = request.executionInput.operationName
        Locale locale = request.executionInput.locale
        errors.collect { GraphQLError error ->
            (GraphQLError) GraphqlErrorBuilder.newError()
                    .message("The operation ${operation} failed.".toString())
                    .path(error.path).locations(error.locations)
                    .extensions([transport: request.transport.name(), locale: locale.toLanguageTag()] as Map<String, Object>)
                    .build()
        }
    }
}
// end::request-customizer[]

@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'errors-customizer-request')
class LocaleFromHeader implements GraphQLExecutionInputContributor {
    @Override
    ExecutionInput contribute(ExecutionInput input, GraphQLExecutionRequest request) {
        String tag = request.httpRequest?.headers?.get('Accept-Language')
        tag ? input.transform { ExecutionInput.Builder builder -> builder.locale(Locale.forLanguageTag(tag)) } : input
    }
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'errors-customizer-request')
class ErrorsCustomizerRequestQueries {

    String erBoom() {
        throw new IllegalStateException('secret detail')
    }

    String erOther() {
        'other'
    }
}
