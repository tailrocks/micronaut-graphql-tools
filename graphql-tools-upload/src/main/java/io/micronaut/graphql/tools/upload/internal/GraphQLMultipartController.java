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
package io.micronaut.graphql.tools.upload.internal;

import graphql.GraphqlErrorBuilder;
import io.micronaut.configuration.graphql.GraphQLExecutionResultHandler;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.GraphQLResponseBody;
import io.micronaut.configuration.graphql.RequiresGraphQL;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.async.propagation.ReactivePropagation;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.RequiresLibraryHttp;
import io.micronaut.graphql.tools.internal.http.GraphQLHttpResponses;
import io.micronaut.graphql.tools.upload.GraphQLUpload;
import io.micronaut.graphql.tools.upload.GraphQLUploadRoute;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.multipart.CompletedFileUpload;
import io.micronaut.http.multipart.CompletedPart;
import io.micronaut.http.server.HttpServerConfiguration;
import io.micronaut.http.server.multipart.MultipartBody;
import io.micronaut.http.server.util.HttpHostResolver;
import io.micronaut.json.JsonMapper;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The route of the GraphQL multipart request specification: a {@code multipart/form-data} POST to the path of the GraphQL
 * endpoint. The transport's own route there accepts every content type and cannot read a multipart body; this one accepts
 * {@code multipart/form-data} only, so the router picks it for that content type.
 *
 * <p>The route carries no {@code @ExecuteOn}: it reads the parts on the thread that receives them and hands the operation to the
 * {@link GraphQLInvocation} bean, which hops to the executor of the library once. Each part is a {@code CompletedPart} that
 * Micronaut completes under {@code micronaut.server.multipart.*} (memory, disk or mixed, with the size limit), so the request is
 * not buffered beyond what the server configuration says. The files are discarded when the response is complete.</p>
 */
@Internal
@GraphQLUploadRoute
@Controller("${graphql.path:/graphql}")
@RequiresGraphQL
@RequiresLibraryHttp
@Requires(property = GraphQLUpload.PREFIX + ".enabled", notEquals = "false")
public final class GraphQLMultipartController {

    private static final Logger LOG = LoggerFactory.getLogger(GraphQLMultipartController.class);

    private final GraphQLInvocation invocation;
    private final GraphQLExecutionResultHandler resultHandler;
    private final GraphQLJsonSerializer serializer;
    private final MultipartRequestReader reader;
    @Nullable
    private final OriginCheck originCheck;

    GraphQLMultipartController(GraphQLInvocation invocation, GraphQLExecutionResultHandler resultHandler,
                               GraphQLJsonSerializer serializer, JsonMapper jsonMapper, HttpServerConfiguration server,
                               HttpHostResolver hosts, GraphQLToolsConfiguration configuration) {
        this.invocation = invocation;
        this.resultHandler = resultHandler;
        this.serializer = serializer;
        this.reader = new MultipartRequestReader(jsonMapper);
        this.originCheck = configuration.getHttp().isCsrfProtection() ? new OriginCheck(server, hosts) : null;
    }

    /**
     * @param body    the parts of the request, each complete when it is emitted
     * @param request the request
     * @return the response of the operation, or a {@code 400} when the request does not follow the specification
     */
    @Post(consumes = MediaType.MULTIPART_FORM_DATA, produces = MediaType.ALL, single = true)
    public Publisher<MutableHttpResponse<String>> post(@Body MultipartBody body, HttpRequest<?> request) {
        MediaType type = GraphQLHttpResponses.negotiate(request);
        // A part that arrives after this method has returned is signalled on a network thread, which does not hold the
        // context of the request: the signals of the body, and with them the start of the operation, run in the one held now.
        Publisher<CompletedPart> parts = ReactivePropagation.propagate(PropagatedContext.getOrEmpty(), body);
        boolean foreign = originCheck != null && !originCheck.allows(request);
        return Mono.defer(() -> {
            List<CompletedPart> received = new ArrayList<>();
            // A refused Accept still reads and discards every part: an upload that nobody reads leaks its buffers.
            return Flux.from(parts).doOnNext(received::add)
                    .then(Mono.defer(() -> foreign ? Mono.just(forbidden()) : type == null ? Mono.just(GraphQLHttpResponses.notAcceptable()) : execute(received, request, type)))
                    .onErrorResume(InvalidMultipartRequestException.class, e -> Mono.just(type == null ? GraphQLHttpResponses.notAcceptable() : invalid(e, type)))
                    .doFinally(signal -> discard(received));
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private Mono<MutableHttpResponse<String>> execute(List<CompletedPart> parts, HttpRequest<?> request,
                                                       MediaType type) {
        Map<String, CompletedPart> byName = new LinkedHashMap<>();
        for (CompletedPart part : parts) {
            if (byName.putIfAbsent(part.getName(), part) != null) {
                throw new InvalidMultipartRequestException("The part '" + part.getName() + "' is sent more than once.");
            }
        }
        GraphQLInvocationData data = reader.read(byName, parts);
        MutableHttpResponse<String> response = HttpResponse.status(HttpStatus.OK);
        return Mono.from(resultHandler.handleExecutionResult(invocation.invoke(data, (HttpRequest) request, response)))
                .map(executed -> {
                    GraphQLResponseBody result = GraphQLHttpResponses.overHttp(executed);
                    return GraphQLHttpResponses.prepare(response, type, result).body(serializer.serialize(result.getSpecification()));
                });
    }

    private MutableHttpResponse<String> forbidden() {
        Map<String, Object> error = Map.of("message", "The origin of this upload is not allowed.");
        return HttpResponse.<String>status(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON_TYPE)
                .body(serializer.serialize(Map.of("errors", List.of(error))));
    }

    private MutableHttpResponse<String> invalid(InvalidMultipartRequestException e, MediaType type) {
        Map<String, Object> error = GraphqlErrorBuilder.newError().message(e.getMessage())
                .extensions(Map.of("code", GraphQLUpload.INVALID_REQUEST_CODE)).build().toSpecification();
        return HttpResponse.<String>status(HttpStatus.BAD_REQUEST).contentType(type).header("Vary", "Accept").body(serializer.serialize(Map.of("errors", List.of(error))));
    }

    /**
     * Releases the parts that nothing has read. A file is discarded; a part that is no file has no {@code discard}, and is released by
     * reading it, which fails without a second release for one that a resolver has read.
     *
     * @param parts the parts of the request, without {@code operations} and {@code map} once they are read
     */
    private static void discard(List<CompletedPart> parts) {
        for (CompletedPart part : parts) {
            try {
                if (part instanceof CompletedFileUpload file) {
                    file.discard();
                } else {
                    part.getBytes();
                }
            } catch (IOException | RuntimeException e) {
                LOG.debug("The part '{}' could not be discarded", part.getName(), e);
            }
        }
    }

}
