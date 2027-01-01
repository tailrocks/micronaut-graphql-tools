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
package io.micronaut.graphql.tools.internal.http;

import io.micronaut.configuration.graphql.GraphQLController;
import io.micronaut.configuration.graphql.GraphQLExecutionResultHandler;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.GraphQLRequestBody;
import io.micronaut.configuration.graphql.GraphQLResponseBody;
import io.micronaut.configuration.graphql.RequiresGraphQL;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.graphql.tools.internal.RequiresLibraryHttp;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.exceptions.HttpStatusException;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The library's HTTP endpoint of the GraphQL transport. It replaces the controller of {@code micronaut-graphql} on the same
 * path ({@code graphql.path}) under the same switch ({@code graphql.enabled}), reads the request the same way and runs it through
 * the {@link GraphQLInvocation} bean exactly as that controller did. What it adds is the response: it produces
 * {@code application/graphql-response+json} and {@code application/json}, negotiated by {@code Accept} (see
 * {@link GraphQLHttpResponses}), and under the first a response without {@code data} has status {@code 400}.
 *
 * <p>The {@code POST} route consumes every content type, so the multipart route of the upload module, which consumes
 * {@code multipart/form-data} only, still wins for that content type. The {@code GET} route and the {@code POST} routes of both controllers produce
 * {@code *}{@code /*} and answer {@code 406} themselves for an {@code Accept} that lists neither type: if the router judged
 * {@code Accept}, it would report {@code 415} from the multipart route when the upload module is on the classpath and
 * {@code 406} when it is not.</p>
 */
@Internal
@Controller("${graphql.path:/graphql}")
@RequiresGraphQL
@RequiresLibraryHttp
@Replaces(GraphQLController.class)
public final class LibraryGraphQLController {

    private final GraphQLInvocation invocation;
    private final GraphQLExecutionResultHandler resultHandler;
    private final GraphQLJsonSerializer serializer;
    private final boolean getAllowed;
    private final boolean csrfProtection;

    LibraryGraphQLController(GraphQLInvocation invocation, GraphQLExecutionResultHandler resultHandler,
                             GraphQLJsonSerializer serializer, GraphQLToolsConfiguration configuration) {
        this.getAllowed = configuration.getHttp().getGet().isEnabled();
        this.csrfProtection = configuration.getHttp().isCsrfProtection();
        this.invocation = invocation;
        this.resultHandler = resultHandler;
        this.serializer = serializer;
    }

    /**
     * @param query         the document
     * @param operationName the name of the operation to run, or null
     * @param variables     the variables as a JSON object, or null
     * @param request       the request
     * @return the response
     */
    @Get(produces = MediaType.ALL, single = true)
    public Publisher<MutableHttpResponse<String>> get(@QueryValue("query") String query,
                                                      @Nullable @QueryValue("operationName") String operationName,
                                                      @Nullable @QueryValue("variables") String variables,
                                                      HttpRequest<?> request) {
        if (!getAllowed) {
            // checked here and not in a filter of the path, so it holds for every request that the router gives this route
            return Flux.just(methodNotAllowed(request));
        }
        MediaType type = GraphQLHttpResponses.negotiate(request);
        if (type == null) {
            return Flux.just(GraphQLHttpResponses.notAcceptable());
        }
        Map<String, Object> parsedVariables;
        try {
            parsedVariables = variablesOf(variables);
        } catch (RuntimeException e) {
            return Flux.just(badRequest(type, "The variables parameter is not a valid JSON object"));
        }
        return execute(query, operationName, parsedVariables, request, type);
    }

    /**
     * @param query         the document of a request whose parameters are in the query string, or null
     * @param operationName the name of the operation to run, or null
     * @param variables     the variables as a JSON object, or null
     * @param body          the body of the request, or null
     * @param request       the request
     * @return the response
     */
    @Post(consumes = MediaType.ALL, produces = MediaType.ALL, single = true)
    public Publisher<MutableHttpResponse<String>> post(@Nullable @QueryValue("query") String query,
                                                       @Nullable @QueryValue("operationName") String operationName,
                                                       @Nullable @QueryValue("variables") String variables,
                                                       @Nullable @Body String body, HttpRequest<?> request) {
        MediaType type = GraphQLHttpResponses.negotiate(request);
        if (type == null) {
            return Flux.just(GraphQLHttpResponses.notAcceptable());
        }
        MediaType contentType = request.getContentType().orElse(null);
        if (csrfProtection && !MediaType.APPLICATION_JSON_TYPE.equals(contentType) && !MediaType.APPLICATION_GRAPHQL_TYPE.equals(contentType)) {
            return Flux.just(refused(type, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The content type must be application/json"));
        }
        String text = body == null ? "" : body;
        if (MediaType.APPLICATION_JSON_TYPE.equals(contentType)) {
            GraphQLRequestBody parsed;
            try {
                parsed = serializer.deserialize(text, GraphQLRequestBody.class);
            } catch (RuntimeException e) {
                return Flux.just(badRequest(type, "The request body is not a valid GraphQL request in JSON"));
            }
            if (parsed == null) {
                return Flux.just(badRequest(type, "The request body is empty"));
            }
            return execute(parsed.getQuery() == null ? "" : parsed.getQuery(), parsed.getOperationName(), parsed.getVariables(), request, type);
        }
        if (query != null) {
            Map<String, Object> parsedVariables;
            try {
                parsedVariables = variablesOf(variables);
            } catch (RuntimeException e) {
                return Flux.just(badRequest(type, "The variables parameter is not a valid JSON object"));
            }
            return execute(query, operationName, parsedVariables, request, type);
        }
        if (MediaType.APPLICATION_GRAPHQL_TYPE.equals(contentType)) {
            return execute(text, null, null, request, type);
        }
        throw new HttpStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Could not process GraphQL request");
    }

    private MutableHttpResponse<String> methodNotAllowed(HttpRequest<?> request) {
        MediaType type = GraphQLHttpResponses.negotiate(request);
        Map<String, Object> error = Map.of("message", "GET is not allowed at this endpoint. Send the request with POST.",
                "extensions", Collections.singletonMap("code", "METHOD_NOT_ALLOWED"));
        MutableHttpResponse<String> response = refused(type == null ? MediaType.APPLICATION_JSON_TYPE : type,
                HttpStatus.METHOD_NOT_ALLOWED, error);
        return response.header("Allow", "POST");
    }

    private MutableHttpResponse<String> badRequest(MediaType type, String message) {
        return refused(type, HttpStatus.BAD_REQUEST, message);
    }

    private MutableHttpResponse<String> refused(MediaType type, HttpStatus status, String message) {
        return refused(type, status, Collections.singletonMap("message", message));
    }

    private MutableHttpResponse<String> refused(MediaType type, HttpStatus status, Map<String, Object> error) {
        Map<String, Object> specification = Collections.singletonMap("errors",
                List.of(error));
        MutableHttpResponse<String> response = HttpResponse.<String>status(status)
                .body(serializer.serialize(new GraphQLResponseBody(specification)));
        return GraphQLHttpResponses.prepare(response, type, true);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> variablesOf(@Nullable String json) {
        return json == null ? Collections.emptyMap() : serializer.deserialize(json, Map.class);
    }

    private Publisher<MutableHttpResponse<String>> execute(String query, @Nullable String operationName,
                                                           @Nullable Map<String, Object> variables, HttpRequest<?> request,
                                                           MediaType type) {
        MutableHttpResponse<String> response = HttpResponse.status(HttpStatus.OK);
        @SuppressWarnings({"rawtypes", "unchecked"})
        Publisher<MutableHttpResponse<String>> result = Publishers.map(
                resultHandler.handleExecutionResult(invocation.invoke(new GraphQLInvocationData(query, operationName, variables),
                        (HttpRequest) request, response)),
                executed -> {
                    GraphQLResponseBody answer = GraphQLHttpResponses.overHttp(executed);
                    return GraphQLHttpResponses.prepare(response, type, answer).body(serializer.serialize(answer));
                });
        return result;
    }

}
