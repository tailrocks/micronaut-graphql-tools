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
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import io.micronaut.configuration.graphql.GraphQLConfiguration;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration;
import io.micronaut.configuration.graphql.ws.GraphQLWsHandler;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation;
import io.micronaut.graphql.tools.internal.execution.SubscriptionFailure;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionInterceptor;
import io.micronaut.graphql.tools.websocket.GraphQLConnectionRequest;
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
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The library's {@code graphql-transport-ws} handler. It replaces the one of {@code micronaut-graphql}, which on core
 * 4.10 fails to open a connection (its message parameter is an abstract class) and keeps its subscriptions in a map that
 * all sessions share. It is active under the transport's own switch, {@code graphql.graphql-ws.enabled}, and serves its
 * path.
 *
 * <p>The message arrives as a {@code String} and is read here, so no abstract type has to be instantiated. Everything the
 * connection needs is in a {@link WsSessionState} in the session's attributes: whether {@code connection_init} was
 * accepted, the attributes of the interceptors, and the operations by id, which only that connection can complete.
 * Every {@code subscribe} is one execution of the library's invocation with the WebSocket transport, the upgrade request,
 * no response and the connection attributes, so the context, the per-execution state and the DataLoader registry are
 * those of that operation. {@code complete} and the close of the connection cancel the operation.</p>
 *
 * <p>With {@code micronaut.graphql.tools.graphql-ws.ping-interval} set, the handler sends {@code ping} itself once the
 * connection is acknowledged: one task of the connection runs at a fixed rate of the interval and sends a ping on every
 * tick, so a proxy sees traffic every interval whatever the client does. A message of the client clears the ping that is
 * unanswered; the time of the oldest unanswered ping is kept. A tick that finds that ping older than {@code pong-timeout}
 * closes the connection instead of pinging, so a silent client is closed at the first tick at or after the timeout (at
 * the next ping time when the timeout is shorter than the interval). The task runs on the scheduler, not on the event
 * loop, and only writes a small frame. Without the interval a connection has no timer after its acknowledgement and a
 * message costs nothing extra.</p>
 *
 * <p>Close codes follow the protocol: 4400 invalid message, 4401 {@code subscribe} before the acknowledgement, 4403 a
 * rejection by an interceptor, 4408 no {@code connection_init} in time or no message after a ping in time (the reason
 * tells the two apart), 4409 an id that is already in use on the connection and 4429 a second {@code connection_init}.</p>
 *
 * <p>With {@code micronaut.graphql.tools.graphql-ws.max-operations} set, a {@code subscribe} that would be the operation
 * past the limit is answered with an {@code error} message (code {@code TOO_MANY_OPERATIONS}) and the connection stays
 * open: the protocol has no close code for it, and an {@code error} message is its answer to an operation that cannot run.
 * A duplicate id still closes with 4409.</p>
 */
@Internal
@ServerWebSocket(
        value = "${" + GraphQLConfiguration.PREFIX + "." + GraphQLWsConfiguration.PATH_CONFIG + ":" + GraphQLWsConfiguration.DEFAULT_PATH + "}",
        subprotocols = "graphql-transport-ws"
)
@Requires(property = GraphQLWsConfiguration.ENABLED_CONFIG, value = StringUtils.TRUE, defaultValue = StringUtils.FALSE)
@Replaces(GraphQLWsHandler.class)
public class LibraryGraphQLWsHandler {

    private static final Logger LOG = LoggerFactory.getLogger(LibraryGraphQLWsHandler.class);
    private static final Argument<Map<String, Object>> OBJECT = Argument.mapOf(String.class, Object.class);
    private static final String GENERIC_FAILURE = "Internal server error.";
    private static final Map<String, Object> PING = Map.of("type", "ping");

    private final GraphQLInvocation invocation;
    private final GraphQLWsConfiguration configuration;
    private final TaskScheduler scheduler;
    private final JsonMapper json;
    private final WsSupport support;
    private final List<GraphQLConnectionInterceptor> interceptors;
    @Nullable
    private final Executor operationExecutor;
    @Nullable
    private final Duration pingInterval;
    private final long pongTimeoutNanos;
    private final int maxOperations;

    /**
     * @param invocation   the invocation of the application: the library's own, unless the application replaced it
     * @param configuration the configuration of the graphql-ws support
     * @param scheduler    schedules the connection initialisation timeout and the pings of the server
     * @param json         reads and writes the messages
     * @param interceptors the connection interceptors, in order
     * @param toolsConfiguration the library's configuration, which names the execution executor and the ping of the server
     * @param executorSelector   finds that executor when the application replaced the invocation
     * @param beanContext        names the executor beans in the failure of an unknown executor
     */
    public LibraryGraphQLWsHandler(GraphQLInvocation invocation, GraphQLWsConfiguration configuration, TaskScheduler scheduler,
                                   JsonMapper json, List<GraphQLConnectionInterceptor> interceptors,
                                   GraphQLToolsConfiguration toolsConfiguration, ExecutorSelector executorSelector,
                                   BeanContext beanContext) {
        this.invocation = invocation;
        this.configuration = configuration;
        this.scheduler = scheduler;
        this.json = json;
        this.support = new WsSupport(invocation, json);
        this.interceptors = interceptors;
        GraphQLToolsConfiguration.WsConfiguration ws = toolsConfiguration.getGraphqlWs();
        this.pingInterval = ws.getPingInterval() == null || ws.getPingInterval().isZero() ? null : ws.getPingInterval();
        this.pongTimeoutNanos = ws.getPongTimeout().toNanos();
        this.maxOperations = ws.getMaxOperations();
        // the interceptors and the customizers of a rejection may block, so they run on the execution executor whichever invocation the application uses
        this.operationExecutor = invocation instanceof LibraryGraphQLInvocation library ? library.executor()
                : LibraryGraphQLInvocation.resolveExecutor(toolsConfiguration.getExecution().getExecutor(), executorSelector, beanContext);
    }

    /**
     * @param session the new session
     * @param request the upgrade request
     */
    @OnOpen
    public void onOpen(WebSocketSession session, HttpRequest<?> request) {
        WsSessionState state = new WsSessionState(request);
        session.put(WsSessionState.KEY, state);
        state.initTimeout(scheduler.schedule(configuration.getConnectionInitWaitTimeout(), () -> {
            if (!state.acknowledged() && !state.closed()) {
                session.close(new CloseReason(4408, "Connection initialisation timeout."));
            }
        }));
    }

    /**
     * @param message the text of one message of the client
     * @param session the session
     */
    @OnMessage
    public void onMessage(String message, WebSocketSession session) {
        WsSessionState state = session.get(WsSessionState.KEY, WsSessionState.class).orElse(null);
        if (state == null) {
            session.close(CloseReason.INTERNAL_ERROR);
            return;
        }
        if (pingInterval != null) {
            state.heard();
        }
        Map<String, Object> parsed;
        String type;
        try {
            parsed = json.readValue(message, OBJECT);
            type = parsed.get("type") instanceof String t ? t : null;
        } catch (IOException | RuntimeException e) {
            invalid(session);
            return;
        }
        if (type == null) {
            invalid(session);
            return;
        }
        switch (type) {
            case "connection_init" -> connectionInit(parsed, session, state);
            case "ping" -> support.send(session, pong(parsed.get("payload"))).subscribe();
            case "pong" -> { }
            case "subscribe" -> subscribe(parsed, session, state);
            case "complete" -> {
                if (parsed.get("id") instanceof String id) {
                    state.cancel(id);
                } else {
                    invalid(session);
                }
            }
            default -> invalid(session);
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
        if (!state.firstInit()) {
            session.close(new CloseReason(4429, "Too many initialisation requests."));
            return;
        }
        state.cancelInitTimeout();
        Map<String, Object> payload = message.get("payload") instanceof Map<?, ?> map ? castMap(map) : Map.of();
        if (interceptors.isEmpty()) {
            acknowledge(session, state, GraphQLConnectionResult.accept());
            return;
        }
        GraphQLConnectionRequest request = new GraphQLConnectionRequest(payload, state.upgradeRequest());
        Runnable intercept = () -> acknowledge(session, state, intercept(request));
        Executor executor = operationExecutor;
        if (executor == null) {
            intercept.run();
            return;
        }
        try {
            executor.execute(intercept);
        } catch (RejectedExecutionException e) {
            LOG.warn("The executor rejected the interceptors of a connection: {}", e.toString());
            session.close(new CloseReason(1013, "Try again later."));
        }
    }

    private GraphQLConnectionResult intercept(GraphQLConnectionRequest request) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        try {
            for (GraphQLConnectionInterceptor interceptor : interceptors) {
                GraphQLConnectionResult result = interceptor.intercept(request);
                if (!result.isAccepted()) {
                    return result;
                }
                attributes.putAll(result.getAttributes());
            }
        } catch (RuntimeException e) {
            LOG.warn("A GraphQLConnectionInterceptor failed, so the connection is rejected: {}", e.toString());
            return GraphQLConnectionResult.reject();
        }
        return GraphQLConnectionResult.accept(attributes);
    }

    private void acknowledge(WebSocketSession session, WsSessionState state, GraphQLConnectionResult result) {
        if (state.closed()) {
            return;
        }
        if (!result.isAccepted()) {
            session.close(new CloseReason(result.getCloseCode(), result.getReason()));
            return;
        }
        state.acknowledge(result.getAttributes());
        support.send(session, Map.of("type", "connection_ack")).subscribe();
        if (pingInterval != null) {
            try {
                state.keepAliveTimer(scheduler.scheduleAtFixedRate(pingInterval, pingInterval, () -> tick(session, state)));
            } catch (RuntimeException e) {
                keepAliveStopped(session, state, "ping", e);
            }
        }
    }

    private static void keepAliveStopped(WebSocketSession session, WsSessionState state, String what, RuntimeException e) {
        if (state.closed() || !session.isOpen()) {
            LOG.debug("The {} of a closed WebSocket connection stopped: {}", what, e.toString());
        } else {
            LOG.warn("The {} of a WebSocket connection stopped, so the server sends it no more pings: {}", what, e.toString());
        }
    }

    private void tick(WebSocketSession session, WsSessionState state) {
        if (state.closed()) {
            return;
        }
        try {
            if (state.pingOrExpired(System.nanoTime(), pongTimeoutNanos)) {
                state.cancelKeepAlive();
                session.close(new CloseReason(4408, "Pong timeout."));
                return;
            }
            support.send(session, PING).subscribe(null, e -> LOG.debug("The ping of a WebSocket connection was not sent: {}", e.toString()));
        } catch (RuntimeException e) {
            state.cancelKeepAlive();
            keepAliveStopped(session, state, "ping", e);
        }
    }

    private void subscribe(Map<String, Object> message, WebSocketSession session, WsSessionState state) {
        if (!(message.get("id") instanceof String id) || id.isEmpty()
                || !(message.get("payload") instanceof Map<?, ?> payload) || !(payload.get("query") instanceof String query)) {
            invalid(session);
            return;
        }
        if (!state.acknowledged()) {
            session.close(new CloseReason(4401, "Unauthorized."));
            return;
        }
        GraphQLInvocationData data = WsSupport.invocationData(query, payload);

        Disposable.Swap handle = Disposables.swap();
        WsSessionState.Registration registration = state.register(id, handle, maxOperations);
        if (registration == WsSessionState.Registration.DUPLICATE) {
            session.close(new CloseReason(4409, "Subscriber for this operation id already exists."));
            return;
        }
        if (registration == WsSessionState.Registration.LIMIT) {
            rejectOperation(session, id, support.rejected(data, state));
            return;
        }
        AtomicBoolean failed = new AtomicBoolean();
        AtomicReference<GraphQLExecutionRequest> request = new AtomicReference<>();
        // deferred: an invocation that throws at once fails the operation, which frees its place, instead of leaking it
        Mono<Void> operation = Flux.defer(() -> support.execute(data, state, request))
                .flatMap(result -> result.getData() instanceof Publisher<?> events
                        ? WsSupport.asResults(events).map(event -> support.customizeErrors(event, request)) : Flux.just(result))
                .concatMap(result -> result(session, id, result, failed, () -> state.finished(id, handle)))
                .then(Mono.defer(() -> failed.get() ? Mono.empty() : finish(state, id, handle, () -> support.send(session, Map.of("id", id, "type", "complete")))));
        handle.update(operation
                .onErrorResume(SubscriptionFailure.class, failure -> finish(state, id, handle, () -> errorOrComplete(session, id, failure.errors(), request)))
                .onErrorResume(failure -> {
                    LOG.warn("The operation '{}' of a WebSocket connection failed: {}", id, failure.toString());
                    return finish(state, id, handle, () -> support.send(session, error(id, List.of(Map.of("message", GENERIC_FAILURE)))));
                })
                .doFinally(signal -> state.finished(id, handle))
                .subscribe());
    }

    /**
     * The id is free before the client can read the message that ends the operation: a client that starts the next
     * operation under the same id on receiving it must not meet the finished one. {@code doFinally} still runs, and is
     * a no-op by then.
     */
    private static Mono<Void> finish(WsSessionState state, String id, Disposable handle, Supplier<Mono<Void>> terminal) {
        return Mono.fromRunnable(() -> state.finished(id, handle)).then(Mono.defer(terminal));
    }

    private Mono<Void> result(WebSocketSession session, String id, ExecutionResult result, AtomicBoolean failed, Runnable free) {
        if (!result.isDataPresent()) {
            // the operation did not execute (it does not parse or validate): an error message ends it, as the protocol says
            failed.set(true);
            free.run();
            return support.send(session, error(id, result.getErrors().stream().map(GraphQLError::toSpecification).toList()));
        }
        Map<String, Object> next = new LinkedHashMap<>();
        next.put("id", id);
        next.put("type", "next");
        next.put("payload", result.toSpecification());
        return support.send(session, next);
    }

    /**
     * An operation that cannot run is answered with an {@code error} message and ends, as the protocol says; the connection
     * stays open. The errors customizers may block, so they run on the executor of the operations, as they do for every other
     * error of an operation, never on the event loop that received the message: a client that keeps hitting the limit must not
     * stall the other connections of that loop. With {@code executor: none} the operations run on the receiving thread, and so
     * does this. The customizers get the view of the operation that did not run, built on the receiving thread.
     */
    private void rejectOperation(WebSocketSession session, String id, AtomicReference<GraphQLExecutionRequest> request) {
        GraphQLError error = tooManyOperations();
        // the customizers run in the context of the operation (its request, its propagated elements), as they do for an execution
        Runnable reject = () -> {
            if (request.get() instanceof ExecutionState operation) {
                try (PropagatedContext.Scope ignored = operation.propagatedContext().propagate()) {
                    errorOrComplete(session, id, List.of(error), request).subscribe();
                }
            } else {
                errorOrComplete(session, id, List.of(error), request).subscribe();
            }
        };
        Executor executor = operationExecutor;
        if (executor == null) {
            reject.run();
            return;
        }
        try {
            executor.execute(reject);
        } catch (RejectedExecutionException e) {
            LOG.warn("The executor rejected the answer to an operation past the limit of a connection: {}", e.toString());
            session.close(new CloseReason(1013, "Try again later."));
        }
    }

    /**
     * Ends the operation with an {@code error} message of the errors after the customizers of the invocation. An error message
     * carries at least one error: a customizer that drops them all ends the operation as completed.
     */
    private Mono<Void> errorOrComplete(WebSocketSession session, String id, List<GraphQLError> errors, AtomicReference<GraphQLExecutionRequest> request) {
        List<Map<String, Object>> customized = support.customizeErrors(errors, request).stream().map(GraphQLError::toSpecification).toList();
        return customized.isEmpty() ? support.send(session, Map.of("id", id, "type", "complete")) : support.send(session, error(id, customized));
    }

    private GraphQLError tooManyOperations() {
        return GraphqlErrorBuilder.newError()
                .message("This connection already runs " + maxOperations + " operations, the most it may.")
                .extensions(Map.of("code", "TOO_MANY_OPERATIONS"))
                .build();
    }

    private static Map<String, Object> error(String id, List<?> errors) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("id", id);
        message.put("type", "error");
        message.put("payload", errors);
        return message;
    }

    /**
     * @param pingPayload the payload of the ping, or {@code null} when it has none; the pong echoes it back
     * @return the pong message, with a {@code payload} key only when the ping had one
     */
    private static Map<String, Object> pong(@Nullable Object pingPayload) {
        Map<String, Object> pong = new LinkedHashMap<>();
        pong.put("type", "pong");
        if (pingPayload != null) {
            pong.put("payload", pingPayload);
        }
        return pong;
    }

    private static void invalid(WebSocketSession session) {
        session.close(new CloseReason(4400, "Invalid message."));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

}
