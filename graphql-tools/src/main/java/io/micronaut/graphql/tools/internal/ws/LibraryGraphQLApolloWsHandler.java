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
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.http.HttpRequest;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.config.PersistedQueryMode;
import io.micronaut.json.JsonMapper;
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
import java.util.LinkedHashMap;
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

    /**
     * @param invocation    the invocation of the application
     * @param json          reads the messages
     * @param configuration the Apollo settings
     * @param toolsConfiguration the library's configuration, which says whether a persisted-query mode is on
     */
    public LibraryGraphQLApolloWsHandler(GraphQLInvocation invocation, JsonMapper json, ApolloWsConfiguration configuration,
                                         GraphQLToolsConfiguration toolsConfiguration) {
        this.support = new WsSupport(invocation, json, toolsConfiguration.getPersistedQueries().getMode() != PersistedQueryMode.OFF);
        this.json = json;
        this.configuration = configuration;
    }

    /**
     * @param session the new session
     * @param request the upgrade request
     */
    @OnOpen
    public void onOpen(WebSocketSession session, HttpRequest<?> request) {
        session.put(WsSessionState.KEY, new WsSessionState(request));
    }

    /**
     * @param message the text of one message of the client
     * @param session the session
     */
    @OnMessage
    public void onMessage(String message, WebSocketSession session) {
        WsSessionState state = session.get(WsSessionState.KEY, WsSessionState.class).orElse(null);
        if (state == null) {
            return;
        }
        Map<String, Object> parsed;
        try {
            parsed = json.readValue(message, OBJECT);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Error deserializing message received from client: {}", message);
            connectionError(session);
            return;
        }
        if (!(parsed.get("type") instanceof String type)) {
            LOG.warn("Type was null on operation message");
            connectionError(session);
            return;
        }
        switch (type) {
            case "connection_init" -> connectionInit(session, state);
            case "start" -> start(parsed, session, state);
            case "stop" -> stop(parsed, session, state);
            case "connection_terminate" -> state.terminate();
            default -> {
                LOG.warn("Could not map {} to a known client type.", type);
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

    private void connectionInit(WebSocketSession session, WsSessionState state) {
        state.acknowledge(Map.of());
        support.send(session, Map.of("type", "connection_ack")).subscribe();
        if (configuration.isKeepAliveEnabled()) {
            state.keepAlive(true);
            support.send(session, Map.of("type", "ka")).subscribe();
        }
    }

    private void connectionError(WebSocketSession session) {
        support.send(session, Map.of("type", "connection_error")).subscribe();
    }

    private void start(Map<String, Object> message, WebSocketSession session, WsSessionState state) {
        if (!(message.get("id") instanceof String id) || id.isEmpty()) {
            LOG.warn("GraphQL operation id is required with type start");
            support.send(session, Map.of("type", "error")).subscribe();
            return;
        }
        Map<?, ?> payload = message.get("payload") instanceof Map<?, ?> map ? map : null;
        String query = payload == null ? null : support.queryOf(payload);
        if (query == null || query.isEmpty() && !support.carriesHash(payload)) {
            LOG.info("Payload was null or query empty for operation {}", id);
            support.send(session, typed(id, "error")).subscribe();
            return;
        }
        GraphQLInvocationData data = WsSupport.invocationData(query, payload);

        Disposable.Swap handle = Disposables.swap();
        if (!state.register(id, handle)) {
            LOG.info("Already subscribed to operation {}", id);
            return;
        }
        AtomicReference<GraphQLExecutionRequest> request = new AtomicReference<>();
        Mono<Void> operation = Flux.from(support.execute(data, state, request))
                .concatMap(result -> result.getData() instanceof Publisher<?> events
                        ? WsSupport.asResults(events).map(event -> support.customizeErrors(event, request)).concatMap(event -> result(session, id, event))
                        : result(session, id, result))
                .then(Mono.defer(() -> finish(state, id, handle, () -> complete(session, id))));
        handle.update(operation
                .onErrorResume(failure -> {
                    LOG.warn("The operation '{}' of a WebSocket connection failed: {}", id, failure.toString());
                    return finish(state, id, handle, () -> support.send(session, typed(id, "error")));
                })
                .doFinally(signal -> state.finished(id, handle))
                .subscribe());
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
