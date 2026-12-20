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

import graphql.GraphQLContext
import graphql.schema.DataFetchingEnvironment
import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.cookie.Cookie
import jakarta.inject.Singleton
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux

import java.security.Principal

// The fixtures of the TCK scenario `http-access`: resolvers that set a cookie and a header on the response, read a header of
// the request, and ask for the response in the plain and in the optional form. A contributor copies the `extensions` of the
// `ExecutionInput` into the context, and a resolver returns them as text.

// tag::http-access[]
@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'http-access')
class HttpAccessQueries {

    boolean haSetCookie(MutableHttpResponse<?> response) {
        response.cookie(Cookie.of('session', 'abc').httpOnly(true).path('/'))
        response.header('X-Resolver', 'set')
        true
    }

    String haRequestExtensions(DataFetchingEnvironment environment) {
        Map<String, Object> extensions = environment.graphQlContext.get('tck.extensions') as Map<String, Object>
        // String.valueOf, not toString(): Groovy writes a Map as [key:value], and the check expects the Java form
        String.valueOf(new TreeMap<String, Object>(extensions))
    }

    String haRequestHeader(HttpRequest<?> request) {
        request.headers.get('X-Tck')
    }

    Boolean haResponse(MutableHttpResponse<?> response) {
        response != null
    }

    boolean haOptionalResponse(Optional<MutableHttpResponse<?>> response) {
        response.isPresent()
    }

    String haRequestPath(HttpRequest<?> request) {
        request.path
    }

    int haRequestIdentity(HttpRequest<?> request) {
        System.identityHashCode(request)
    }

    String haPrincipal(Principal principal) {
        principal == null ? 'none' : principal.name
    }

    String haMutationRequestHeader(HttpRequest<?> request) {
        request.headers.get('X-Tck')
    }

    boolean haMutationOptionalResponse(Optional<MutableHttpResponse<?>> response) {
        response.isPresent()
    }

    Boolean haMutationResponse(MutableHttpResponse<?> response) {
        response != null
    }

    Publisher<String> haSubscriptionRequestHeader(HttpRequest<?> request) {
        Flux.just(request.headers.get('X-Tck'))
    }

    Publisher<Boolean> haSubscriptionOptionalResponse(Optional<MutableHttpResponse<?>> response) {
        Flux.just(response.isPresent())
    }

    Publisher<Boolean> haSubscriptionResponse(MutableHttpResponse<?> response) {
        Flux.just(response != null)
    }
}
// end::http-access[]

// tag::request-extensions[]
@CompileStatic
@Singleton
@Requires(property = 'tck.scenario', value = 'http-access')
class ExtensionsContributor implements GraphQLContextContributor {

    @Override
    void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
        context.put('tck.extensions', request.executionInput.extensions)
    }
}
// end::request-extensions[]
