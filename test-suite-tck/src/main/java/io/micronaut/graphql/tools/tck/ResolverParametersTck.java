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
package io.micronaut.graphql.tools.tck;

import graphql.ExecutionResult;
import graphql.GraphQLError;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MutableHttpResponse;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.micronaut.graphql.tools.tck.Wire.expect;

/**
 * Resolver parameter checks for direct invocation calls with or without HTTP request and response objects.
 */
public final class ResolverParametersTck {

    private ResolverParametersTck() {
    }

    /**
     * Checks that a resolver changes the response object supplied to the invocation.
     */
    public static void suppliedResponse() {
        var request = HttpRequest.GET("/graphql");
        request.setUserPrincipal(() -> "alice");
        MutableHttpResponse<String> response = HttpResponse.ok();
        ExecutionResult result = invoke("{ paramRequest paramResponse paramOptionalResponse paramPrincipal }", request, response);
        expect(List.of(), result.getErrors(), result.toSpecification());
        expect(Map.of("paramRequest", "/graphql", "paramResponse", true, "paramOptionalResponse", true, "paramPrincipal", "alice"),
                result.getData(), result.toSpecification());
        expect("set", response.getHeaders().get("X-Resolver"), response.getHeaders());
    }

    /**
     * Checks the empty optional response and the absent request and principal.
     */
    public static void absentRequest() {
        ExecutionResult result = invoke("{ paramRequest paramOptionalResponse paramPrincipal }", null, null);
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("paramRequest", null);
        expected.put("paramOptionalResponse", false);
        expected.put("paramPrincipal", null);
        expect(List.of(), result.getErrors(), result.toSpecification());
        expect(expected, result.getData(), result.toSpecification());
    }

    /**
     * Checks that an unavailable plain response fails only its own field and explains the optional form.
     */
    public static void absentResponse() {
        ExecutionResult result = invoke("{ paramResponse paramOptionalResponse }", null, null);
        List<GraphQLError> errors = result.getErrors();
        expect(1, errors.size(), result.toSpecification());
        GraphQLError error = errors.get(0);
        expect("HTTP_RESPONSE_UNAVAILABLE", error.getExtensions().get("code"), error);
        expect(List.of("paramResponse"), error.getPath(), error);
        expect("The HTTP response of Query.paramResponse is unavailable: this operation has none. "
                + "Declare the parameter as Optional<MutableHttpResponse<?>> to run over both HTTP and WebSocket.",
                error.getMessage(), error);
        Map<String, Object> expected = new LinkedHashMap<>();
        expected.put("paramResponse", null);
        expected.put("paramOptionalResponse", false);
        expect(expected, result.getData(), result.toSpecification());
    }

    /**
     * Checks that a context value read by its type fails its own field, with the code and the keys, when the context
     * holds several values of the type or none.
     */
    public static void contextValueByTypeFailures() {
        ExecutionResult result = invoke("{ paramByTypeAmbiguous paramByTypeAbsent }", null, null);
        List<GraphQLError> errors = result.getErrors();
        expect(2, errors.size(), result.toSpecification());
        GraphQLError ambiguous = errors.get(0);
        expect("CONTEXT_VALUE_AMBIGUOUS", ambiguous.getExtensions().get("code"), ambiguous);
        expect(List.of("paramByTypeAmbiguous"), ambiguous.getPath(), ambiguous);
        expect("The context value of parameter period of Query.paramByTypeAmbiguous cannot be read by its type "
                + "java.time.Period: the GraphQL context holds several values of that type, under the keys "
                + "[tck.periodA, tck.periodB].", ambiguous.getMessage(), ambiguous);
        GraphQLError absent = errors.get(1);
        expect("CONTEXT_VALUE_ABSENT", absent.getExtensions().get("code"), absent);
        expect(List.of("paramByTypeAbsent"), absent.getPath(), absent);
        expect("The context value of parameter date of Query.paramByTypeAbsent cannot be read by its type "
                + "java.time.LocalDate: the GraphQL context holds no value of that type.", absent.getMessage(), absent);
    }

    private static ExecutionResult invoke(String query, HttpRequest<?> request, MutableHttpResponse<String> response) {
        try (ApplicationContext context = ApplicationContext.builder().properties(Tck.applicationProperties("resolver-parameters")).start()) {
            GraphQLInvocation invocation = context.getBean(GraphQLInvocation.class);
            ExecutionResult result = Mono.from(invocation.invoke(new GraphQLInvocationData(query, null, Map.of()), request, response))
                    .block(Duration.ofSeconds(10));
            if (result == null) {
                throw new AssertionError("The invocation completed without a result for " + query);
            }
            return result;
        }
    }

}
