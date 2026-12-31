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
import graphql.language.OperationDefinition;
import graphql.parser.Parser;
import io.micronaut.configuration.graphql.GraphQLConfiguration;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.GraphQLResponseBody;
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsConfiguration;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsController;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse;
import io.micronaut.configuration.graphql.ws.apollo.GraphQLApolloWsResponse.ServerType;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation;
import io.micronaut.graphql.tools.internal.protection.GetMutationGuard;
import io.micronaut.graphql.tools.internal.protection.MutationOverGetException;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionInterceptor;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionResult;
import io.micronaut.http.HttpRequest;
import io.micronaut.json.JsonMapper;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.scheduling.executor.ExecutorSelector;
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketSession;
import io.micronaut.websocket.annotation.OnClose;
import io.micronaut.websocket.annotation.OnMessage;
import io.micronaut.websocket.annotation.OnOpen;
import io.micronaut.websocket.annotation.ServerWebSocket;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import reactor.util.context.Context;

/**
 * The deprecated Apollo {@code graphql-ws} sub-protocol ({@code subscriptions-transport-ws}), served by the library in place of
 * the controller of {@code micronaut-graphql}, which reads no payload of {@code connection_init}. It keeps what that controller did:
 * the same switch ({@code graphql.graphql-apollo-ws.enabled}, default {@code false}), path and sub-protocol, the same messages
 * ({@code connection_init} answered with {@code connection_ack}, and {@code ka} when the keep-alive is on, {@code start} answered
 * with {@code data} or {@code error} messages and {@code complete}, {@code stop}, {@code connection_terminate}, and
 * {@code connection_error} for a message that does not parse), written the way it wrote them: as a
 * {@link GraphQLApolloWsResponse} through the {@link GraphQLJsonSerializer} of the application. What changes is that each
 * {@code start} is one execution of the library's invocation with the WebSocket transport, so the attributes of the connection
 * reach it, and that a connection owns its operations.
 *
 * <p>The payload of {@code connection_init} goes to the {@link GraphQLConnectionInterceptor} beans, as it does for
 * {@code graphql-transport-ws}: an acceptance gives {@code connection_ack} and the attributes of the connection, a rejection gives
 * {@code connection_error} and a close with the code and the reason of the rejection. The Apollo client sends {@code start} without
 * waiting for the acknowledgement, so the messages that follow a {@code connection_init} wait for its decision, in order, and are
 * dropped when it rejects, or when the connection closes first; a client that sends more than {@value WsSessionState#MAX_WAITING} of them
 * before the decision is closed with {@code 4429}. With an interceptor, a {@code start} on a connection that sent no {@code connection_init} is refused
 * with {@code connection_error} and the close code {@code 4401}, and a second {@code connection_init} closes the connection with
 * {@code 4429}.</p>
 *
 * <p>The wait for {@code connection_init} is bounded as it is for {@code graphql-transport-ws}: by the same setting,
 * {@code graphql.graphql-ws.connection-init-wait-timeout}, and with the same close, {@code 4408} and the reason
 * {@code Connection initialisation timeout.}, without a {@code connection_error} first, because no {@code connection_init} was
 * there to answer. The timer is cancelled by the decision of the interceptors, an acceptance or a rejection, by the close of the
 * connection and, when no interceptor exists, by the first valid {@code start}, which needs no {@code connection_init} then. So a decision
 * that never completes is bounded too, and so is a connection that sent {@code connection_terminate} and nothing else.</p>
 *
 * <p><b>Audience.</b> Internal. Not part of the API; do not import it. Key types: LibraryGraphQLApolloWsHandler.</p>
 *
 * @deprecated the protocol is deprecated by its authors; the library removes it in a later major release
 */
@Internal
@Deprecated
@ServerWebSocket(value = "${" + GraphQLConfiguration.PREFIX + "." + GraphQLApolloWsConfiguration.PATH_CONFIG + ":"
        + GraphQLApolloWsConfiguration.DEFAULT_PATH + "}", subprotocols = "graphql-ws")
@Requires(property = GraphQLApolloWsConfiguration.ENABLED_CONFIG, value = StringUtils.TRUE, defaultValue = StringUtils.FALSE)
@Replaces(GraphQLApolloWsController.class)
public class LibraryGraphQLApolloWsHandler {

    private static final Logger LOG = LoggerFactory.getLogger(LibraryGraphQLApolloWsHandler.class);
    private static final Argument<Map<String, Object>> OBJECT = Argument.mapOf(String.class, Object.class);

    private final GraphQLInvocation invocation;
    private final JsonMapper json;
    private final GraphQLJsonSerializer serializer;
    private final GraphQLApolloWsConfiguration configuration;
    private final GraphQLWsConfiguration wsConfiguration;
    private final TaskScheduler scheduler;
    private final ConnectionInterceptors interceptors;
    private final GraphQLToolsConfiguration.WsConfiguration limits;

    /**
     * @param invocation         the invocation of the application
     * @param json               reads the messages
     * @param serializer         writes the messages, as {@code micronaut-graphql} did
     * @param configuration      the Apollo settings of {@code micronaut-graphql}
     * @param wsConfiguration    the {@code graphql-transport-ws} settings, whose initialisation timeout the Apollo protocol shares
     * @param scheduler          schedules the connection initialisation timeout
     * @param interceptors       the connection interceptors, in order
     * @param toolsConfiguration the library's configuration, which names the execution executor
     * @param executorSelector   finds that executor when the application replaced the invocation
     * @param beanContext        names the executor beans in the failure of an unknown executor
     */
    public LibraryGraphQLApolloWsHandler(GraphQLInvocation invocation, JsonMapper json, GraphQLJsonSerializer serializer,
                                         GraphQLApolloWsConfiguration configuration, GraphQLWsConfiguration wsConfiguration,
                                         TaskScheduler scheduler, List<GraphQLConnectionInterceptor> interceptors,
                                         GraphQLToolsConfiguration toolsConfiguration, ExecutorSelector executorSelector,
                                         BeanContext beanContext) {
        this.invocation = invocation;
        this.json = json;
        this.serializer = serializer;
        this.configuration = configuration;
        this.wsConfiguration = wsConfiguration;
        this.scheduler = scheduler;
        this.limits = toolsConfiguration.getGraphqlWs();
        this.interceptors = new ConnectionInterceptors(interceptors, invocation, toolsConfiguration, executorSelector, beanContext);
    }

    /**
     * @param session the new session
     * @param request the upgrade request
     */
    @OnOpen
    public void onOpen(WebSocketSession session, HttpRequest<?> request) {
        WsSessionState state = new WsSessionState(request, session, scheduler, limits);
        session.put(WsSessionState.KEY, state);
        state.startInitTimeout(scheduler, wsConfiguration.getConnectionInitWaitTimeout(), session);
    }

    /**
     * @param message the text of one message of the client
     * @param session the session
     * @return {@code null}, or what completes once the unwritten answers are within their bound, which pauses the reading
     */
    @OnMessage
    @Nullable
    public Publisher<Void> onMessage(String message, WebSocketSession session) {
        WsSessionState state = session.get(WsSessionState.KEY, WsSessionState.class).orElse(null);
        if (state == null) {
            return null;
        }
        Map<String, Object> parsed;
        try {
            parsed = json.readValue(message, OBJECT);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Error deserializing a message of {} characters received from a client", message.length());
            connectionError(session);
            return state.readGate();
        }
        if (parsed == null) {
            LOG.warn("A message of the client is the JSON value null");
            connectionError(session);
            return state.readGate();
        }
        if (!(parsed.get("type") instanceof String type)) {
            LOG.warn("Type was null on operation message");
            connectionError(session);
            return state.readGate();
        }
        if ("connection_init".equals(type)) {
            connectionInit(parsed, session, state);
        } else {
            boolean taken = state.afterDecision(() -> handle(type, parsed, session, state), failure -> {
                // neither the type, a text of the client, nor the text of the failure is logged
                LOG.warn("An Apollo message failed, so the connection is closed: {}", failure.getClass().getName());
                session.close(CloseReason.INTERNAL_ERROR);
            });
            if (!taken) {
                LOG.warn("More than {} Apollo messages wait for the decision of the interceptors, so the connection is closed", WsSessionState.MAX_WAITING);
                // the state first: it cancels the timer, which must not close the session a second time
                state.close();
                session.close(new CloseReason(4429, "Too many messages before the connection was accepted."));
            }
        }
        return state.readGate();
    }

    /** As the controller of {@code micronaut-graphql} did, an exception of the server while a message is handled is answered with {@code connection_error} and the connection stays open. */
    private void handle(String type, Map<String, Object> parsed, WebSocketSession session, WsSessionState state) {
        try {
            switch (type) {
                case "start" -> start(parsed, session, state);
                case "stop" -> stop(parsed, session, state);
                case "connection_terminate" -> state.terminate();
                default -> {
                    LOG.warn("A message of the client has an unknown type");
                    connectionError(session);
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("An Apollo message could not be handled: {}", e.getClass().getName());
            connectionError(session);
        }
    }

    /**
     * @param session the session that closed: every operation of it is cancelled and its state is released
     */
    @OnClose
    public void onClose(WebSocketSession session) {
        session.get(WsSessionState.KEY, WsSessionState.class).ifPresent(state -> {
            state.close();
            session.remove(WsSessionState.KEY);
        });
    }

    private void connectionInit(Map<String, Object> message, WebSocketSession session, WsSessionState state) {
        // with an interceptor, a second connection_init would ask it again for the same connection
        if (interceptors.present() && !state.firstInit()) {
            session.close(new CloseReason(4429, "Too many initialisation requests."));
            return;
        }
        Map<String, Object> payload = message.get("payload") instanceof Map<?, ?> map ? castMap(map) : Map.of();
        CompletableFuture<Boolean> decided = new CompletableFuture<>();
        state.awaitDecision(decided);
        interceptors.decide(payload, state.upgradeRequest(), result -> acknowledge(session, state, result, decided),
                () -> closeAndRelease(session, state, new CloseReason(1013, "Try again later."), decided),
                failure -> closeAndRelease(session, state, CloseReason.INTERNAL_ERROR, decided));
    }

    /** The connection cannot go on when its decision could not be made or answered: it is closed, and the waiting messages are dropped. */
    private static void closeAndRelease(WebSocketSession session, WsSessionState state, CloseReason reason, CompletableFuture<Boolean> decided) {
        state.cancelInitTimeout();
        try {
            session.close(reason);
        } finally {
            decided.complete(false);
        }
    }

    /**
     * Answers the decision and completes {@code decided} with it. On an acceptance the waiting messages run only once
     * {@code connection_ack} is written: the decision may be made on another thread than the one that reads the connection, and a
     * write from another thread is queued behind the writes of that thread, so an answer to a waiting {@code start} could otherwise
     * reach the client before the acknowledgement. A failed write closes the connection with {@code 1011} and drops the waiting messages.
     */
    private void acknowledge(WebSocketSession session, WsSessionState state, GraphQLConnectionResult result, CompletableFuture<Boolean> decided) {
        state.cancelInitTimeout();
        if (state.closed()) {
            decided.complete(false);
            return;
        }
        if (!result.isAccepted()) {
            reject(session, result.getCloseCode(), result.getReason());
            decided.complete(false);
            return;
        }
        state.acknowledge(result.getAttributes());
        Mono<Void> answer = send(session, new GraphQLApolloWsResponse(ServerType.GQL_CONNECTION_ACK));
        if (configuration.isKeepAliveEnabled()) {
            state.keepAlive(true);
            answer = answer.then(Mono.defer(() -> send(session, new GraphQLApolloWsResponse(ServerType.GQL_CONNECTION_KEEP_ALIVE))));
        }
        answer.subscribe(null, failure -> {
            LOG.debug("The acknowledgement of a connection could not be written, so it is closed: {}", failure.getClass().getName());
            closeAndRelease(session, state, CloseReason.INTERNAL_ERROR, decided);
        }, () -> decided.complete(true));
    }

    /** The protocol's refusal of a connection: {@code connection_error} with the reason, then the close. */
    private void reject(WebSocketSession session, int code, String reason) {
        send(session, new GraphQLApolloWsResponse(ServerType.GQL_CONNECTION_ERROR, null, new GraphQLResponseBody(Map.of("message", reason))))
                .onErrorResume(e -> Mono.empty())
                .doFinally(signal -> session.close(new CloseReason(code, reason)))
                .subscribe();
    }

    private void connectionError(WebSocketSession session) {
        send(session, new GraphQLApolloWsResponse(ServerType.GQL_CONNECTION_ERROR)).subscribe();
    }

    private void start(Map<String, Object> message, WebSocketSession session, WsSessionState state) {
        if (interceptors.present()) {
            if (!state.acknowledged()) {
                reject(session, 4401, "Unauthorized.");
                return;
            }
        }
        if (!(message.get("id") instanceof String id) || id.isEmpty()) {
            LOG.warn("GraphQL operation id is required with type start");
            send(session, new GraphQLApolloWsResponse(ServerType.GQL_ERROR)).subscribe();
            return;
        }
        if (!(message.get("payload") instanceof Map<?, ?> payload) || !(payload.get("query") instanceof String query) || query.isEmpty()) {
            LOG.info("Payload was null or query empty for an operation");
            send(session, new GraphQLApolloWsResponse(ServerType.GQL_ERROR, id)).subscribe();
            return;
        }
        Object operationName = payload.get("operationName");
        // the library's invocation refuses a mutation in the final ExecutionInput; an invocation of the application is all there is to look at here
        if (!(invocation instanceof LibraryGraphQLInvocation)
                && selectsMutation(query, operationName instanceof String name ? name : null, id, session)) {
            return;
        }
        if (!interceptors.present()) {
            // without an interceptor a valid start needs no connection_init, so it ends the wait as connection_init does; a junk one does not
            state.cancelInitTimeout();
        }
        Object variables = payload.get("variables");
        @SuppressWarnings("unchecked")
        GraphQLInvocationData data = new GraphQLInvocationData(query, operationName instanceof String name ? name : null,
                variables instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of());

        if (state.full(id)) {
            refuse(session, id, state.tooManyOperations(), WsSessionState.TOO_MANY_OPERATIONS_CODE).subscribe();
            return;
        }
        Disposable.Swap handle = Disposables.swap();
        if (!state.register(id, handle)) {
            LOG.info("An operation with the id of a new one already runs");
            return;
        }
        CompletableFuture<Void> ended = new CompletableFuture<>();
        if (invocation instanceof LibraryGraphQLInvocation) {
            // an operation that is stopped while a resolver runs counts against the limit until the resolver returns
            state.runsUntil(handle, ended);
        }
        Publisher<ExecutionResult> results;
        try {
            results = execute(data, state);
        } catch (RuntimeException e) {
            // the id is free again for the next start
            ended.complete(null);
            state.finished(id, handle);
            throw e;
        }
        AtomicReference<Throwable> endedBy = new AtomicReference<>();
        Mono<Void> operation = Flux.from(results)
                .contextWrite(Context.of(LibraryGraphQLInvocation.ENDS, ended))
                .concatMap(result -> result.getData() instanceof Publisher<?> events
                        ? LibraryGraphQLWsHandler.asResults(events, endedBy).concatMap(event -> result(session, id, event))
                        : result(session, id, result))
                .then(Mono.defer(() -> LibraryGraphQLWsHandler.endOf(endedBy, () -> finish(state, id, handle, () -> complete(session, id)))));
        handle.update(operation
                .onErrorResume(failure -> {
                    MutationOverGetException refusal = refusalOf(failure);
                    if (refusal != null) {
                        LOG.info("A mutation was refused: a mutation cannot be executed over the Apollo protocol");
                        return finish(state, id, handle, () -> refuse(session, id, refusal));
                    }
                    LOG.warn("An operation of a WebSocket connection failed: {}", failure.getClass().getName());
                    return finish(state, id, handle, () -> send(session, new GraphQLApolloWsResponse(ServerType.GQL_ERROR, id)));
                })
                .doFinally(signal -> state.finished(id, handle))
                .subscribe());
    }

    /**
     * The upgrade of a WebSocket is a {@code GET} that a page of another site can start with the cookies of the user, and the library
     * checks no origin, so a mutation over this protocol stays refused on this line, as it was when {@code micronaut-graphql} invoked
     * it with that {@code GET}. The library's invocation refuses it in the {@code ExecutionInput} that it executes, after the
     * customizer of the application; this is the check of the query as the client sent it, for an invocation of the application.
     * The client is told, which it was not: an {@code error} message with the id of the operation, in the words and with the code of
     * the guard against a mutation over {@code GET}.
     *
     * @return whether the operation is a mutation, which is refused and not executed
     */
    private boolean selectsMutation(String query, @Nullable String operationName, String id, WebSocketSession session) {
        OperationDefinition mutation;
        try {
            mutation = GetMutationGuard.selectedMutation(Parser.parse(query), operationName);
        } catch (RuntimeException e) {
            // a document that does not parse is answered by the execution, like any other
            return false;
        }
        if (mutation == null) {
            return false;
        }
        LOG.info("A mutation was refused: a mutation cannot be executed over the Apollo protocol");
        refuse(session, id, MutationOverGetException.overApollo(mutation.getName())).subscribe();
        return true;
    }

    private Mono<Void> refuse(WebSocketSession session, String id, MutationOverGetException refusal) {
        return refuse(session, id, refusal.getMessage(), "METHOD_NOT_ALLOWED");
    }

    private Mono<Void> refuse(WebSocketSession session, String id, String message, String code) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("message", message);
        error.put("extensions", Map.of("code", code));
        return send(session, new GraphQLApolloWsResponse(ServerType.GQL_ERROR, id, new GraphQLResponseBody(Map.of("errors", List.of(error)))));
    }

    @Nullable
    private static MutationOverGetException refusalOf(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof MutationOverGetException refusal) {
                return refusal;
            }
        }
        return null;
    }

    private Publisher<ExecutionResult> execute(GraphQLInvocationData data, WsSessionState state) {
        if (invocation instanceof LibraryGraphQLInvocation library) {
            return library.executeOverApollo(data, state.upgradeRequest(), ConvertibleValues.of(state.attributes()));
        }
        return invocation.invoke(data, state.upgradeRequest(), null);
    }

    private void stop(Map<String, Object> message, WebSocketSession session, WsSessionState state) {
        if (message.get("id") instanceof String id && state.cancel(id)) {
            complete(session, id).subscribe();
        }
    }

    private Mono<Void> complete(WebSocketSession session, String id) {
        return send(session, new GraphQLApolloWsResponse(ServerType.GQL_COMPLETE, id));
    }

    private Mono<Void> result(WebSocketSession session, String id, ExecutionResult result) {
        Map<String, Object> specification = result.toSpecification();
        boolean failed = specification.get("errors") instanceof Collection<?> errors && !errors.isEmpty();
        return send(session, new GraphQLApolloWsResponse(failed ? ServerType.GQL_ERROR : ServerType.GQL_DATA, id,
                new GraphQLResponseBody(specification)));
    }

    private Mono<Void> send(WebSocketSession session, GraphQLApolloWsResponse response) {
        if (!session.isOpen()) {
            return Mono.empty();
        }
        return WsSessionState.write(session, serializer.serialize(response));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    /** The id is free before the client can read the message that ends the operation. */
    private static Mono<Void> finish(WsSessionState state, String id, Disposable handle, Supplier<Mono<Void>> terminal) {
        return Mono.fromRunnable(() -> state.finished(id, handle)).then(Mono.defer(terminal));
    }
}
