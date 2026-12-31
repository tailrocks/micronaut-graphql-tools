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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executor;
import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import io.micronaut.websocket.CloseReason;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import io.micronaut.core.propagation.PropagatedContext;
import graphql.GraphqlErrorBuilder;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQLError;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.GraphQLResponseBody;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation;
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData;
import io.micronaut.websocket.WebSocketSession;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Operators;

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

    private static final Logger LOG = LoggerFactory.getLogger(WsSupport.class);

    private final GraphQLInvocation invocation;
    private final GraphQLJsonSerializer serializer;
    private final boolean persistedQueries;

    /**
     * @param invocation       the invocation of the application
     * @param serializer       writes the messages, as it writes the responses over HTTP
     * @param persistedQueries whether a persisted-query mode is on, which lets a payload name its query by the hash alone
     */
    WsSupport(GraphQLInvocation invocation, GraphQLJsonSerializer serializer, boolean persistedQueries) {
        this.invocation = invocation;
        this.serializer = serializer;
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
    @Nullable String queryOf(Map<?, ?> payload) {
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
     * @param handle    the registered handle of the operation, which holds its place until the execution ends
     * @return the publisher of the outer result
     */
    Publisher<ExecutionResult> execute(GraphQLInvocationData data, WsSessionState state, AtomicReference<GraphQLExecutionRequest> operation,
                                       Disposable handle) {
        ConvertibleValues<Object> attributes = ConvertibleValues.of(state.attributes());
        if (invocation instanceof LibraryGraphQLInvocation library) {
            // an operation that is stopped while a resolver runs counts against the limit until the resolver returns
            CompletableFuture<Void> ended = new CompletableFuture<>();
            state.runsUntil(handle, ended);
            return Flux.from(library.execute(data, GraphQLTransport.WEBSOCKET, state.upgradeRequest(), null, attributes, operation))
                    .contextWrite(context -> context.put(LibraryGraphQLInvocation.ENDS, ended));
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

    /**
     * The events one at a time and in order, also when the customizers of one run on another thread.
     *
     * @param events    the events, which end without an error, see {@link #asResults}
     * @param operation the operation that {@link #execute} started
     * @param ahead     how many events graphql-java may execute at the same time; with more than one they can arrive in another
     *                  order
     * @return the events with their errors customized
     */
    Flux<ExecutionResult> customizeEvents(Flux<ExecutionResult> events, AtomicReference<GraphQLExecutionRequest> operation, int ahead) {
        if (invocation instanceof LibraryGraphQLInvocation library && library.customizesAwayFromNonBlockingThreads()) {
            // a request made after a hop needs a new task of the executor; when it takes none, the subscription ends with an error
            return events.concatMap(event -> library.customizeErrorsWhereAllowed(event, operation.get()), ahead);
        }
        return events.map(event -> customizeErrors(event, operation));
    }

    List<GraphQLError> customizeErrors(List<GraphQLError> errors, AtomicReference<GraphQLExecutionRequest> operation) {
        return customizeErrors(ExecutionResultImpl.newExecutionResult().errors(errors).build(), operation).getErrors();
    }

    /**
     * The events of a subscription as results. An error of the source does not travel through the operators after this one, which
     * end at once on an error and would discard the events that are queued in front of a slow write and cancel the write in
     * progress: it ends the events as a completion and is kept in {@code endedBy}, for {@link #endOf} to raise once every event
     * is written. Cancelling the operation is not affected. The cost is one holder and one operator for each subscription,
     * and one uncontended lock for each event.
     * <p>
     * graphql-java hands on an event on the thread that completes its last field, so the events whose fields complete later
     * arrive from several threads at once, which the operators after this one do not allow: without the serializing step they
     * lose events. It comes first: before it there is only the step of the invocation for the errors of unwritable values,
     * which keeps no state between events.
     *
     * @param events  the events of the subscription
     * @param endedBy receives the error that ends the events, if one does
     * @return the events as results
     */
    @SuppressWarnings("unchecked")
    static Flux<ExecutionResult> asResults(Publisher<?> events, AtomicReference<Throwable> endedBy) {
        return Flux.from((Publisher<Object>) events)
                .transform(Operators.<Object, Object>lift((source, actual) -> Operators.serialize(actual)))
                .onErrorResume(failure -> {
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

    /**
     * Answers an operation that the connection may not run, past its limit. The errors customizers may block, so they run on
     * the executor of the operations, as they do for every other error of an operation, never on the event loop that received
     * the message: a client that keeps hitting the limit must not stall the other connections of that loop. With
     * {@code executor: none} the operations run on the receiving thread, and so does this. The customizers get the view of the
     * operation that did not run, built on the receiving thread, and run in its context (its request, its propagated elements).
     *
     * @param session  the session of the connection
     * @param executor the executor of the operations, or null
     * @param request  the view of the operation, see {@link #rejected}
     * @param answer   writes the answer
     */
    void answerPastLimit(WebSocketSession session, @Nullable Executor executor, AtomicReference<GraphQLExecutionRequest> request,
                         Supplier<Mono<Void>> answer) {
        // the next message is read once this one is answered, so one connection has no more than one such task waiting
        Runnable release = WsSessionState.holdReading(session);
        Runnable reject = () -> {
            try {
                if (!session.isOpen()) {
                    return;
                }
                if (request.get() instanceof ExecutionState operation) {
                    try (PropagatedContext.Scope ignored = operation.propagatedContext().propagate()) {
                        answer.get().subscribe();
                    }
                } else {
                    answer.get().subscribe();
                }
            } finally {
                release.run();
            }
        };
        if (executor == null) {
            reject.run();
            return;
        }
        try {
            executor.execute(reject);
        } catch (RejectedExecutionException e) {
            release.run();
            LOG.warn("The executor rejected the answer to an operation past the limit of a connection: {}", e.getClass().getName());
            session.close(new CloseReason(1013, "Try again later."));
        }
    }

    /**
     * @param maxOperations the limit of the connection
     * @return the error that refuses an operation past it
     */
    static GraphQLError tooManyOperations(int maxOperations) {
        return GraphqlErrorBuilder.newError()
                .message("This connection already runs " + maxOperations + " operations, the most it may.")
                .extensions(Map.of("code", "TOO_MANY_OPERATIONS"))
                .build();
    }

    Mono<Void> send(WebSocketSession session, Map<String, Object> message) {
        if (!session.isOpen()) {
            return Mono.empty();
        }
        String text;
        try {
            text = write(message);
        } catch (RuntimeException e) {
            return Mono.error(e);
        }
        return WsSessionState.write(session, text);
    }

    /**
     * A message is written as the body of an HTTP response is, by the same serializer: the JSON mapper of the application may leave out
     * the empty values of a map (the default of Micronaut does), and {@link GraphQLResponseBody} keeps them, as it does over HTTP.
     */
    private String write(Map<String, Object> message) {
        return serializer.serialize(new GraphQLResponseBody(message));
    }
}
