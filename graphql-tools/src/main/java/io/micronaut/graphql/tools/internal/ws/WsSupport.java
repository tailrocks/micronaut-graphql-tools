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
package io.micronaut.graphql.tools.internal.ws;

import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQLError;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation;
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.websocket.WebSocketSession;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * What the WebSocket handlers of the library share: running an operation through the invocation of the application, applying
 * the errors customizers to the events of a subscription, and writing a message to a session.
 */
@Internal
final class WsSupport {

    private final GraphQLInvocation invocation;
    private final JsonMapper json;
    private final boolean persistedQueries;

    /**
     * @param invocation       the invocation of the application
     * @param json             reads and writes the messages
     * @param persistedQueries whether a persisted-query mode is on, which lets a payload name its query by the hash alone
     */
    WsSupport(GraphQLInvocation invocation, JsonMapper json, boolean persistedQueries) {
        this.invocation = invocation;
        this.json = json;
        this.persistedQueries = persistedQueries;
    }

    /**
     * The operation of a {@code subscribe} message of {@code graphql-transport-ws} or a {@code start} message of the Apollo protocol. A
     * payload member of the wrong JSON type is ignored, as {@code variables} always was; a request with non-empty extensions carries them.
     *
     * @param query   the document
     * @param payload the payload of the message
     * @return the operation to run
     */
    @SuppressWarnings("unchecked")
    static GraphQLInvocationData invocationData(String query, Map<?, ?> payload) {
        String name = payload.get("operationName") instanceof String text ? text : null;
        Map<String, Object> variables = payload.get("variables") instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
        return payload.get("extensions") instanceof Map<?, ?> extensions && !extensions.isEmpty()
                ? new ExtensionsInvocationData(query, name, variables, (Map<String, Object>) extensions)
                : new GraphQLInvocationData(query, name, variables);
    }

    /**
     * The query of a {@code subscribe} or {@code start} payload. Both protocols require a {@code query} member. With a persisted-query
     * mode on, a client names the query by its hash, so a payload with {@code extensions.persistedQuery} and no {@code query} member has
     * the empty query; with the mode {@code off} the rule is the strict one.
     *
     * @param payload the payload of the message
     * @return the text, or null for a payload that is refused
     */
    @Nullable
    String queryOf(Map<?, ?> payload) {
        if (payload.get("query") instanceof String query) {
            return query;
        }
        return carriesHash(payload) ? "" : null;
    }

    /**
     * @param payload the payload of the message
     * @return whether a persisted-query mode is on and the payload has a {@code persistedQuery} extension, which names the query by its hash
     */
    boolean carriesHash(Map<?, ?> payload) {
        return persistedQueries && payload.get("extensions") instanceof Map<?, ?> extensions && extensions.get("persistedQuery") != null;
    }

    /**
     * @param data      the operation
     * @param state     the state of the connection
     * @param operation receives the operation when it is subscribed, for {@link #customizeErrors(ExecutionResult, AtomicReference)}
     * @return the publisher of the outer result
     */
    Publisher<ExecutionResult> execute(GraphQLInvocationData data, WsSessionState state, AtomicReference<GraphQLExecutionRequest> operation) {
        ConvertibleValues<Object> attributes = ConvertibleValues.of(state.attributes());
        if (invocation instanceof LibraryGraphQLInvocation library) {
            return library.execute(data, GraphQLTransport.WEBSOCKET, state.upgradeRequest(), null, attributes, operation);
        }
        return invocation.invoke(data, state.upgradeRequest(), null);
    }

    /**
     * The operation of a {@code subscribe} that is answered without running, for the customizers of the error that rejects it.
     *
     * @param data  the operation
     * @param state the state of the connection
     * @return a holder with the view of the operation, or an empty one when the invocation is not the library's and so customizes nothing
     */
    AtomicReference<GraphQLExecutionRequest> rejected(GraphQLInvocationData data, WsSessionState state) {
        AtomicReference<GraphQLExecutionRequest> operation = new AtomicReference<>();
        if (invocation instanceof LibraryGraphQLInvocation library) {
            operation.set(library.rejected(data, GraphQLTransport.WEBSOCKET, state.upgradeRequest(), ConvertibleValues.of(state.attributes())));
        }
        return operation;
    }

    /**
     * Applies the errors customizers of the library's invocation to an outer result; each event is a response of its own.
     *
     * @param result    the outer result
     * @param operation the operation that {@link #execute} started
     * @return the result with its errors customized, or the result itself when the invocation is not the library's
     */
    ExecutionResult customizeErrors(ExecutionResult result, AtomicReference<GraphQLExecutionRequest> operation) {
        return invocation instanceof LibraryGraphQLInvocation library ? library.customizeErrors(result, operation.get()) : result;
    }

    List<GraphQLError> customizeErrors(List<GraphQLError> errors, AtomicReference<GraphQLExecutionRequest> operation) {
        return customizeErrors(ExecutionResultImpl.newExecutionResult().errors(errors).build(), operation).getErrors();
    }

    /**
     * The events of a subscription as results. An error of the source does not travel through the operators after this one, which
     * end at once on an error and would discard the events that are queued in front of a slow write and cancel the write in
     * progress: it ends the events as a completion and is kept in {@code endedBy}, for {@link #endOf} to raise once every event
     * is written. Cancelling the operation is not affected. The cost is one holder and one operator for each subscription,
     * and nothing for each event.
     *
     * @param events  the events of the subscription
     * @param endedBy receives the error that ends the events, if one does
     * @return the events as results
     */
    @SuppressWarnings("unchecked")
    static Flux<ExecutionResult> asResults(Publisher<?> events, AtomicReference<Throwable> endedBy) {
        return Flux.from((Publisher<Object>) events).onErrorResume(failure -> {
            endedBy.compareAndSet(null, failure);
            return Flux.empty();
        }).map(event -> {
            if (event instanceof ExecutionResult result) {
                return result;
            }
            throw new IllegalArgumentException("A subscription event is a " + event.getClass().getName() + ", not an ExecutionResult");
        });
    }

    /**
     * What ends an operation after its events: the error that ended them, or else {@code complete}. Call it when the operation
     * subscribes to it, after the events, as {@code Mono.defer} does.
     *
     * @param endedBy  what {@link #asResults} kept
     * @param complete ends an operation whose events completed
     * @return the end of the operation
     */
    static Mono<Void> endOf(AtomicReference<Throwable> endedBy, Supplier<Mono<Void>> complete) {
        Throwable failure = endedBy.get();
        return failure != null ? Mono.error(failure) : complete.get();
    }

    Mono<Void> send(WebSocketSession session, Map<String, Object> message) {
        if (!session.isOpen()) {
            return Mono.empty();
        }
        try {
            return Mono.from(session.send(write(message))).then();
        } catch (IOException e) {
            return Mono.error(e);
        }
    }

    /**
     * The mapper may omit a null map value, and then the map that holds nothing else, so a data object with only a null
     * field would lose its payload. A message that holds a null map value is written as a tree, which keeps every null;
     * any other message goes to the mapper as it is, without a copy.
     */
    private String write(Map<String, Object> message) throws IOException {
        return json.writeValueAsString(holdsNullMapValue(message) ? tree(message) : message);
    }

    private static boolean holdsNullMapValue(@Nullable Object value) {
        if (value instanceof Map<?, ?> map) {
            for (Object entry : map.values()) {
                if (entry == null || holdsNullMapValue(entry)) {
                    return true;
                }
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                if (holdsNullMapValue(item)) {
                    return true;
                }
            }
        }
        return false;
    }

    private JsonNode tree(@Nullable Object value) throws IOException {
        if (value == null) {
            return JsonNode.nullNode();
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, JsonNode> fields = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                fields.put(String.valueOf(entry.getKey()), tree(entry.getValue()));
            }
            return JsonNode.createObjectNode(fields);
        }
        if (value instanceof List<?> list) {
            List<JsonNode> items = new ArrayList<>(list.size());
            for (Object item : list) {
                items.add(tree(item));
            }
            return JsonNode.createArrayNode(items);
        }
        return json.writeValueToTree(value);
    }
}
