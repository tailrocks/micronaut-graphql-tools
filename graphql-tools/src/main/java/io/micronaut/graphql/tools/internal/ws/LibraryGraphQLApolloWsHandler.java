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

import graphql.GraphQLError;
import graphql.ExecutionResult;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.annotation.Value;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.config.PersistedQueryMode;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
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
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The deprecated Apollo {@code graphql-ws} sub-protocol ({@code subscriptions-transport-ws}), served by the library because
 * {@code micronaut-graphql} 5 removed its own handler. It keeps what {@code micronaut-graphql} 4 did: the same switch
 * ({@code graphql.graphql-apollo-ws.enabled}, default {@code false}), the same path and sub-protocol, and the messages
 * {@code connection_init} (answered with {@code connection_ack}, and {@code ka} when the keep-alive is on), {@code start}
 * (answered with {@code data} or {@code error} messages and {@code complete}), {@code stop} and
 * {@code connection_terminate}. A message that does not parse is answered with {@code connection_error}. Like the
 * {@code graphql-transport-ws} handler, each {@code start} is one execution of the library's invocation with the WebSocket
 * transport, and a connection owns its operations.
 *
 * <p>The payload of {@code connection_init} goes to the {@link GraphQLConnectionInterceptor} beans, as it does for
 * {@code graphql-transport-ws}: an acceptance gives {@code connection_ack} and the attributes of the connection, a rejection gives
 * {@code connection_error} and a close with the code and the reason of the rejection. The Apollo client sends {@code start} without
 * waiting for the acknowledgement, so the messages that follow a {@code connection_init} wait for its decision, in order, and are
 * dropped when it rejects, or when the connection closes first; a client that sends more than {@value WsSessionState#MAX_WAITING} of them
 * before the decision is closed with {@code 4429}. With an interceptor, a {@code start} on a connection that sent no {@code connection_init} is refused
 * with {@code connection_error} and the close code {@code 4401}.</p>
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
@ServerWebSocket(value = "${" + ApolloWsConfiguration.PATH_CONFIG + ":" + ApolloWsConfiguration.DEFAULT_PATH + "}", subprotocols = "graphql-ws")
@Requires(property = ApolloWsConfiguration.ENABLED_CONFIG, value = StringUtils.TRUE, defaultValue = StringUtils.FALSE)
public class LibraryGraphQLApolloWsHandler {

    private static final Logger LOG = LoggerFactory.getLogger(LibraryGraphQLApolloWsHandler.class);
    private static final Argument<Map<String, Object>> OBJECT = Argument.mapOf(String.class, Object.class);

    private final WsSupport support;
    private final JsonMapper json;
    private final ApolloWsConfiguration configuration;
    private final Duration initTimeout;
    private final TaskScheduler scheduler;
    private final ConnectionInterceptors interceptors;
    private final GraphQLToolsConfiguration.WsConfiguration limits;

    /**
     * @param invocation         the invocation of the application
     * @param json               reads the messages
     * @param serializer         writes the messages, as it writes the responses over HTTP
     * @param configuration      the Apollo settings
     * @param initTimeout        the initialisation timeout, {@code graphql.graphql-ws.connection-init-wait-timeout}, which the Apollo protocol
     *                           shares; read as a property so that it applies with the {@code graphql-transport-ws} endpoint off
     * @param scheduler          schedules the connection initialisation timeout
     * @param interceptors       the connection interceptors, in order
     * @param toolsConfiguration the library's configuration, which names the execution executor and says whether a persisted-query mode is on
     * @param executorSelector   finds that executor when the application replaced the invocation
     * @param beanContext        names the executor beans in the failure of an unknown executor
     */
    public LibraryGraphQLApolloWsHandler(GraphQLInvocation invocation, JsonMapper json, GraphQLJsonSerializer serializer, ApolloWsConfiguration configuration,
                                         @Value("${graphql.graphql-ws.connection-init-wait-timeout:15s}") Duration initTimeout, TaskScheduler scheduler,
                                         List<GraphQLConnectionInterceptor> interceptors, GraphQLToolsConfiguration toolsConfiguration,
                                         ExecutorSelector executorSelector, BeanContext beanContext) {
        this.support = new WsSupport(invocation, serializer, toolsConfiguration.getPersistedQueries().getMode() != PersistedQueryMode.OFF);
        this.json = json;
        this.configuration = configuration;
        this.initTimeout = initTimeout;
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
        state.startInitTimeout(scheduler, initTimeout, session);
    }

    /**
     * @param message the text of one message of the client
     * @param session the session
     * @return {@code null}, or a publisher that completes once the unwritten answers are within their bound, which pauses the
     * reading; declared as {@code Object}, because Micronaut 5 takes a declared publisher type for one that is never {@code null}
     */
    @OnMessage
    public @Nullable Object onMessage(String message, WebSocketSession session) {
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

    private void handle(String type, Map<String, Object> parsed, WebSocketSession session, WsSessionState state) {
        switch (type) {
            case "start" -> start(parsed, session, state);
            case "stop" -> stop(parsed, session, state);
            case "connection_terminate" -> state.terminate();
            default -> {
                LOG.warn("A message of the client has an unknown type");
                connectionError(session);
            }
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
        Mono<Void> answer = support.send(session, Map.of("type", "connection_ack"));
        if (configuration.isKeepAliveEnabled()) {
            state.keepAlive(true);
            answer = answer.then(Mono.defer(() -> support.send(session, Map.of("type", "ka"))));
        }
        answer.subscribe(null, failure -> {
            LOG.debug("The acknowledgement of a connection could not be written, so it is closed: {}", failure.getClass().getName());
            closeAndRelease(session, state, CloseReason.INTERNAL_ERROR, decided);
        }, () -> decided.complete(true));
    }

    /** The protocol's refusal of a connection: {@code connection_error} with the reason, then the close. */
    private void reject(WebSocketSession session, int code, String reason) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("type", "connection_error");
        error.put("payload", Map.of("message", reason));
        support.send(session, error)
                .onErrorResume(e -> Mono.empty())
                .doFinally(signal -> session.close(new CloseReason(code, reason)))
                .subscribe();
    }

    private void connectionError(WebSocketSession session) {
        support.send(session, Map.of("type", "connection_error")).subscribe();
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
            support.send(session, Map.of("type", "error")).subscribe();
            return;
        }
        Map<?, ?> payload = message.get("payload") instanceof Map<?, ?> map ? map : null;
        String query = payload == null ? null : support.queryOf(payload);
        if (query == null || query.isEmpty() && !support.carriesHash(payload)) {
            LOG.info("Payload was null or query empty for an operation");
            support.send(session, typed(id, "error")).subscribe();
            return;
        }
        if (!interceptors.present()) {
            // without an interceptor a valid start needs no connection_init, so it ends the wait as connection_init does; a junk one does not
            state.cancelInitTimeout();
        }
        GraphQLInvocationData data = WsSupport.invocationData(query, payload);

        Disposable.Swap handle = Disposables.swap();
        WsSessionState.Registration registration = state.register(id, handle, limits.getMaxOperations());
        if (registration == WsSessionState.Registration.DUPLICATE) {
            LOG.info("An operation with the id of a new one already runs");
            return;
        }
        if (registration == WsSessionState.Registration.LIMIT) {
            refusePastLimit(session, id, support.rejected(data, state));
            return;
        }
        AtomicReference<GraphQLExecutionRequest> request = new AtomicReference<>();
        AtomicReference<Throwable> endedBy = new AtomicReference<>();
        Mono<Void> operation = Flux.from(support.execute(data, state, request, handle))
                .concatMap(result -> result.getData() instanceof Publisher<?> events
                        ? support.customizeEvents(WsSupport.asResults(events, endedBy), request, 1).concatMap(event -> result(session, id, event))
                        : result(session, id, result))
                .then(Mono.defer(() -> WsSupport.endOf(endedBy, () -> finish(state, id, handle, () -> complete(session, id)))));
        handle.update(operation
                .onErrorResume(failure -> {
                    LOG.warn("An operation of a WebSocket connection failed: {}", failure.getClass().getName());
                    return finish(state, id, handle, () -> support.send(session, typed(id, "error")));
                })
                .doFinally(signal -> state.finished(id, handle))
                .subscribe());
    }

    /** Answers a {@code start} past the limit of the connection with an {@code error} message of its id. */
    private void refusePastLimit(WebSocketSession session, String id, AtomicReference<GraphQLExecutionRequest> request) {
        support.answerPastLimit(session, interceptors.executor(), request, () -> {
            List<GraphQLError> errors = support.customizeErrors(List.of(WsSupport.tooManyOperations(limits.getMaxOperations())), request);
            if (errors.isEmpty()) {
                return complete(session, id);
            }
            Map<String, Object> message = typed(id, "error");
            message.put("payload", Map.of("errors", errors.stream().map(GraphQLError::toSpecification).toList()));
            return support.send(session, message);
        });
    }

    private void stop(Map<String, Object> message, WebSocketSession session, WsSessionState state) {
        if (message.get("id") instanceof String id && state.cancel(id)) {
            complete(session, id).subscribe();
        }
    }

    private Mono<Void> complete(WebSocketSession session, String id) {
        return support.send(session, typed(id, "complete"));
    }

    private Mono<Void> result(WebSocketSession session, String id, ExecutionResult result) {
        Map<String, Object> message = typed(id, result.getErrors().isEmpty() ? "data" : "error");
        message.put("payload", result.toSpecification());
        return support.send(session, message);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

    private static Map<String, Object> typed(String id, String type) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", type);
        message.put("id", id);
        return message;
    }

    /** The id is free before the client can read the message that ends the operation. */
    private static Mono<Void> finish(WsSessionState state, String id, Disposable handle, Supplier<Mono<Void>> terminal) {
        return Mono.fromRunnable(() -> state.finished(id, handle)).then(Mono.defer(terminal));
    }
}
