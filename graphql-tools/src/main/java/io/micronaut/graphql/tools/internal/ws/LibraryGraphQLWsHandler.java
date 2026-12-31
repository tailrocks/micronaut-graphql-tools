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
import io.micronaut.configuration.graphql.GraphQLConfiguration;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.configuration.graphql.GraphQLJsonSerializer;
import io.micronaut.configuration.graphql.GraphQLResponseBody;
import io.micronaut.configuration.graphql.ws.GraphQLWsConfiguration;
import io.micronaut.configuration.graphql.ws.GraphQLWsHandler;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation;
import io.micronaut.graphql.tools.internal.execution.SubscriptionFailure;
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
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Operators;
import reactor.util.concurrent.Queues;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import reactor.util.context.Context;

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
 * <p>Close codes follow the protocol: 4400 invalid message, 4401 {@code subscribe} before the acknowledgement, 4403 a
 * rejection by an interceptor, 4408 no {@code connection_init} in time, 4409 an id that is already in use on the
 * connection and 4429 a second {@code connection_init}.</p>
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

    private final GraphQLInvocation invocation;
    private final GraphQLWsConfiguration configuration;
    private final TaskScheduler scheduler;
    private final JsonMapper json;
    private final GraphQLJsonSerializer serializer;
    private final ConnectionInterceptors interceptors;
    private final GraphQLToolsConfiguration.WsConfiguration limits;

    /**
     * @param invocation   the invocation of the application: the library's own, unless the application replaced it
     * @param configuration the configuration of the graphql-ws support
     * @param scheduler    schedules the connection initialisation timeout
     * @param json         reads the messages
     * @param serializer   writes the messages, as it writes the responses over HTTP
     * @param interceptors the connection interceptors, in order
     * @param toolsConfiguration the library's configuration, which names the execution executor
     * @param executorSelector   finds that executor when the application replaced the invocation
     * @param beanContext        names the executor beans in the failure of an unknown executor
     */
    public LibraryGraphQLWsHandler(GraphQLInvocation invocation, GraphQLWsConfiguration configuration, TaskScheduler scheduler,
                                   JsonMapper json, GraphQLJsonSerializer serializer,
                                   List<GraphQLConnectionInterceptor> interceptors,
                                   GraphQLToolsConfiguration toolsConfiguration, ExecutorSelector executorSelector,
                                   BeanContext beanContext) {
        this.invocation = invocation;
        this.configuration = configuration;
        this.scheduler = scheduler;
        this.json = json;
        this.serializer = serializer;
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
        state.startInitTimeout(scheduler, configuration.getConnectionInitWaitTimeout(), session);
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
            session.close(CloseReason.INTERNAL_ERROR);
            return null;
        }
        Map<String, Object> parsed;
        String type;
        try {
            parsed = json.readValue(message, OBJECT);
            type = parsed.get("type") instanceof String t ? t : null;
        } catch (IOException | RuntimeException e) {
            invalid(session);
            return null;
        }
        if (type == null) {
            invalid(session);
            return null;
        }
        switch (type) {
            case "connection_init" -> connectionInit(parsed, session, state);
            case "ping" -> send(session, pong(parsed.get("payload"))).subscribe();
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
        return state.readGate();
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
        interceptors.decide(payload, state.upgradeRequest(), result -> acknowledge(session, state, result),
                () -> session.close(new CloseReason(1013, "Try again later.")), failure -> session.close(CloseReason.INTERNAL_ERROR));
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
        send(session, Map.of("type", "connection_ack")).subscribe();
    }

    @SuppressWarnings("unchecked")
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
        Object operationName = payload.get("operationName");
        Object variables = payload.get("variables");
        GraphQLInvocationData data = new GraphQLInvocationData(query, operationName instanceof String name ? name : null,
                variables instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of());

        if (state.full(id)) {
            send(session, error(id, List.of(Map.of("message", state.tooManyOperations(),
                    "extensions", Map.of("code", WsSessionState.TOO_MANY_OPERATIONS_CODE))))).subscribe();
            return;
        }
        Disposable.Swap handle = Disposables.swap();
        if (!state.register(id, handle)) {
            session.close(new CloseReason(4409, "Subscriber for this operation id already exists."));
            return;
        }
        AtomicBoolean failed = new AtomicBoolean();
        AtomicReference<Throwable> endedBy = new AtomicReference<>();
        CompletableFuture<Void> ended = new CompletableFuture<>();
        if (invocation instanceof LibraryGraphQLInvocation) {
            // an operation that is stopped while a resolver runs counts against the limit until the resolver returns
            state.runsUntil(handle, ended);
        }
        Mono<Void> operation = Flux.from(execute(data, state))
                .contextWrite(Context.of(LibraryGraphQLInvocation.ENDS, ended))
                .flatMap(result -> result.getData() instanceof Publisher<?> events ? customizeEvents(asResults(events, endedBy)) : Flux.just(result))
                .concatMap(result -> result(session, id, result, failed, () -> state.finished(id, handle)))
                .then(Mono.defer(() -> failed.get() ? Mono.empty() : endOf(endedBy, () -> finish(state, id, handle, () -> send(session, Map.of("id", id, "type", "complete"))))));
        handle.update(operation
                .onErrorResume(SubscriptionFailure.class, failure -> customizeFailure(failure.errors()).flatMap(customized -> {
                    List<Map<String, Object>> errors = customized.getErrors().stream().map(GraphQLError::toSpecification).toList();
                    // an error message carries at least one error: a customizer that drops them all ends the operation as completed
                    return finish(state, id, handle, () -> errors.isEmpty() ? send(session, Map.of("id", id, "type", "complete")) : send(session, error(id, errors)));
                }))
                .onErrorResume(failure -> {
                    // neither the id, a text of the client, nor the text of the failure, which may quote one, is logged
                    LOG.warn("An operation of a WebSocket connection failed: {}", failure.getClass().getName());
                    return finish(state, id, handle, () -> send(session, error(id, List.of(Map.of("message", GENERIC_FAILURE)))));
                })
                .doFinally(signal -> state.finished(id, handle))
                .subscribe());
    }

    private Publisher<ExecutionResult> execute(GraphQLInvocationData data, WsSessionState state) {
        ConvertibleValues<Object> attributes = ConvertibleValues.of(state.attributes());
        if (invocation instanceof LibraryGraphQLInvocation library) {
            return library.execute(data, GraphQLTransport.WEBSOCKET, state.upgradeRequest(), null, attributes);
        }
        return invocation.invoke(data, state.upgradeRequest(), null);
    }

    @SuppressWarnings("unchecked")
    /** The outer result went through the errors customizers of the library's invocation; each event is a response of its own. */
    private ExecutionResult customizeErrors(ExecutionResult result) {
        return invocation instanceof LibraryGraphQLInvocation library ? library.customizeErrors(result) : result;
    }

    /** The events one at a time and in order, also when the customizers of one run on another thread. */
    private Flux<ExecutionResult> customizeEvents(Flux<ExecutionResult> events) {
        if (invocation instanceof LibraryGraphQLInvocation library && library.customizesAwayFromNonBlockingThreads()) {
            // events are asked for ahead, as the flatMap of the caller does without a customizer: a request made after a hop
            // would need a new task of the executor, which may take none, and that would end the subscription
            return events.concatMap(library::customizeErrorsWhereAllowed, Queues.XS_BUFFER_SIZE);
        }
        return events.map(this::customizeErrors);
    }

    /** The thread that the failure of a source arrives on may be one that must not block, when the executor took no more events. */
    private Mono<ExecutionResult> customizeFailure(List<GraphQLError> errors) {
        ExecutionResult result = ExecutionResultImpl.newExecutionResult().errors(errors).build();
        return invocation instanceof LibraryGraphQLInvocation library ? library.customizeErrorsWhereAllowed(result) : Mono.just(result);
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
            return send(session, error(id, result.getErrors().stream().map(GraphQLError::toSpecification).toList()));
        }
        Map<String, Object> next = new LinkedHashMap<>();
        next.put("id", id);
        next.put("type", "next");
        next.put("payload", result.toSpecification());
        return send(session, next);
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

    private Mono<Void> send(WebSocketSession session, Map<String, Object> message) {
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

    private static void invalid(WebSocketSession session) {
        session.close(new CloseReason(4400, "Invalid message."));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }

}
