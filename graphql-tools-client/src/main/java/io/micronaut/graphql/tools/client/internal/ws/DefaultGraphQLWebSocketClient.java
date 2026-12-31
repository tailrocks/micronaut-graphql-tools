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
package io.micronaut.graphql.tools.client.internal.ws;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.internal.Outcome;
import io.micronaut.graphql.tools.client.internal.SessionHandshake;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.internal.serde.OperationRequest;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.websocket.WebSocketClient;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Runs the subscriptions of {@link GraphQLWebSocketClient} over a Micronaut WebSocket client that the registry owns. Each subscription
 * opens a connection of its own.
 */
@Internal
public final class DefaultGraphQLWebSocketClient implements GraphQLWebSocketClient {

    private final WebSocketClient transport;
    private final GraphQLCodec codec;
    private final TaskScheduler scheduler;
    private final Duration ackTimeout;
    private final @Nullable Duration idleTimeout;
    private final int maxPendingResults;
    private final String path;
    private final @Nullable Consumer<MutableHttpRequest<?>> handshake;
    private final AbandonedHandshakes abandoned;
    private final @Nullable String service;

    /**
     * Creates a client.
     *
     * @param transport  the WebSocket client of the registry, which this client never closes
     * @param codec      the codec of requests and responses
     * @param scheduler  the scheduler of the acknowledgement timeout
     * @param ackTimeout how long a subscription waits for {@code connection_ack}
     * @param idleTimeout the {@code read-idle-timeout} of the transport, or {@code null} when it has none
     * @param maxPendingResults the maximum number of subscription results waiting for delivery
     * @param path       the path of the WebSocket endpoint
     */
    public DefaultGraphQLWebSocketClient(WebSocketClient transport, GraphQLCodec codec, TaskScheduler scheduler, Duration ackTimeout,
                                         @Nullable Duration idleTimeout, int maxPendingResults, String path) {
        this(transport, codec, scheduler, ackTimeout, idleTimeout, maxPendingResults, path, null, new AbandonedHandshakes(), null);
    }

    DefaultGraphQLWebSocketClient(WebSocketClient transport, GraphQLCodec codec, TaskScheduler scheduler, Duration ackTimeout,
                                  @Nullable Duration idleTimeout, int maxPendingResults, String path, AbandonedHandshakes abandoned,
                                  @Nullable String service) {
        this(transport, codec, scheduler, ackTimeout, idleTimeout, maxPendingResults, path, null, abandoned, service);
    }

    private DefaultGraphQLWebSocketClient(WebSocketClient transport, GraphQLCodec codec, TaskScheduler scheduler, Duration ackTimeout,
                                          @Nullable Duration idleTimeout, int maxPendingResults, String path,
                                          @Nullable Consumer<MutableHttpRequest<?>> handshake, AbandonedHandshakes abandoned,
                                          @Nullable String service) {
        this.transport = transport;
        this.codec = codec;
        this.scheduler = scheduler;
        this.ackTimeout = ackTimeout;
        this.idleTimeout = idleTimeout;
        this.maxPendingResults = maxPendingResults;
        this.path = path;
        this.handshake = handshake;
        this.abandoned = abandoned;
        this.service = service;
    }

    /**
     * Returns a client of the same connection settings whose handshake request first goes through the step of a session, then through the
     * customizer of the subscription.
     *
     * @param serverPath the path of the handshake on the server, which the cookies of the session are matched against
     * @param session    what the session adds to the handshake request
     * @return the client
     */
    public GraphQLWebSocketClient bound(String serverPath, SessionHandshake session) {
        return new DefaultGraphQLWebSocketClient(transport, codec, scheduler, ackTimeout, idleTimeout, maxPendingResults, path,
                http -> session.apply(http, serverPath), abandoned, service);
    }

    @Override
    public <D> Publisher<GraphQLResponse<D>> subscribe(GraphQLRequest<D> request) {
        return subscribe(request, null, null);
    }

    @Override
    public <D> Publisher<GraphQLResponse<D>> subscribe(GraphQLRequest<D> request, @Nullable Object connectionPayload) {
        return subscribe(request, connectionPayload, null);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <D> Publisher<GraphQLResponse<D>> subscribe(GraphQLRequest<D> request, @Nullable Object connectionPayload,
                                                       @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        if (request.getTimeout() != null) {
            throw new IllegalArgumentException("A subscription has no deadline, so its request must not set a timeout: "
                    + "the connection acknowledgement timeout bounds the handshake, and the subscriber ends the stream");
        }
        Argument<?> responseType = codec.responseType(request.getDataType(), false);
        Function<JsonNode, GraphQLResponse<D>> decoder = node -> (GraphQLResponse<D>) codec.decode(node, responseType, false);
        return publisher(() -> new String(codec.encode(request), StandardCharsets.UTF_8), connectionPayload, customizer, decoder);
    }

    @Override
    public <V, R> Publisher<GraphQLResponse<R>> subscribe(OperationDescriptor<V, R> operation) {
        return subscribe(operation, null, null);
    }

    @Override
    public <V, R> Publisher<GraphQLResponse<R>> subscribe(OperationDescriptor<V, R> operation, @Nullable Object connectionPayload) {
        return subscribe(operation, connectionPayload, null);
    }

    @Override
    public <V, R> Publisher<GraphQLResponse<R>> subscribe(OperationDescriptor<V, R> operation, @Nullable Object connectionPayload,
                                                          @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        return publisher(() -> new String(codec.encode(operation), StandardCharsets.UTF_8), connectionPayload, customizer,
                node -> codec.decodePayload(operation, node));
    }

    /**
     * Subscribes to the operation of a declarative client method.
     *
     * @param request           the call
     * @param connectionPayload the payload of {@code connection_init}, or {@code null} for none
     * @param customizer        changes the handshake request, or {@code null} for none
     * @param unwrap            whether the {@code data} is an object with one root field and the result is the value of that field
     * @param outcome           {@link Outcome#RESPONSE} for each {@link GraphQLResponse}, {@link Outcome#DATA} for each {@code data}, which
     *                          fails the stream when a result carries errors
     * @return a cold publisher: each subscription of it opens a connection
     */
    public Publisher<Object> subscribeOperation(OperationRequest request, @Nullable Object connectionPayload,
                                                @Nullable Consumer<MutableHttpRequest<?>> customizer, boolean unwrap, Outcome outcome) {
        Function<JsonNode, GraphQLResponse<Object>> decoder = node -> {
            @SuppressWarnings("unchecked")
            GraphQLResponse<Object> response = (GraphQLResponse<Object>) codec.decode(node, request.responseType(), unwrap);
            return response;
        };
        Publisher<GraphQLResponse<Object>> responses = publisher(() -> new String(codec.encode(request), StandardCharsets.UTF_8),
                connectionPayload, customizer, decoder);
        if (outcome == Outcome.RESPONSE) {
            return subscriber -> responses.subscribe(new MappingSubscriber(subscriber, response -> response));
        }
        return subscriber -> responses.subscribe(new MappingSubscriber(subscriber, GraphQLResponse::dataOrThrow));
    }

    private <R> Publisher<GraphQLResponse<R>> publisher(java.util.function.Supplier<String> body, @Nullable Object connectionPayload,
                                                        @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                                        Function<JsonNode, GraphQLResponse<R>> decoder) {
        return subscriber -> {
            SubscriptionConnection<R> connection;
            try {
                String init = connectionPayload == null ? "{\"type\":\"connection_init\"}"
                        : "{\"type\":\"connection_init\",\"payload\":" + codec.encodeConnectionPayload(connectionPayload) + "}";
                String subscribe = "{\"id\":\"" + SubscriptionConnection.ID + "\",\"type\":\"subscribe\",\"payload\":" + body.get() + "}";
                MutableHttpRequest<?> http = HttpRequest.GET(path);
                if (handshake != null) {
                    handshake.accept(http);
                }
                if (customizer != null) {
                    customizer.accept(http);
                }
                AbandonedHandshakes.Endpoint endpoint = abandoned.endpoint(
                        (service == null ? "" : "the GraphQL client '" + service + "' at ") + "path " + http.getPath());
                GraphQLTransportException refusal = endpoint.refusal();
                if (refusal != null) {
                    throw refusal;
                }
                connection = new SubscriptionConnection<>(transport, http, codec, scheduler, ackTimeout, idleTimeout, maxPendingResults, init,
                        subscribe, decoder, subscriber, endpoint);
            } catch (RuntimeException e) {
                subscriber.onSubscribe(NoSubscription.INSTANCE);
                subscriber.onError(e);
                return;
            }
            subscriber.onSubscribe(connection);
            connection.start();
        };
    }

    /**
     * Maps each result and ends the stream with the failure of the mapping, which cancels the connection. A result that maps to
     * {@code null} is skipped, because a Reactive Streams signal is never null.
     */
    private static final class MappingSubscriber implements Subscriber<GraphQLResponse<Object>>, Subscription {

        private final Subscriber<? super Object> downstream;
        private final Function<GraphQLResponse<Object>, Object> mapping;
        private Subscription upstream;
        private volatile boolean done;

        MappingSubscriber(Subscriber<? super Object> downstream, Function<GraphQLResponse<Object>, Object> mapping) {
            this.downstream = downstream;
            this.mapping = mapping;
        }

        @Override
        public void onSubscribe(Subscription subscription) {
            upstream = subscription;
            downstream.onSubscribe(this);
        }

        @Override
        public void onNext(GraphQLResponse<Object> response) {
            if (done) {
                return;
            }
            Object mapped;
            try {
                mapped = mapping.apply(response);
            } catch (RuntimeException e) {
                done = true;
                upstream.cancel();
                downstream.onError(e);
                return;
            }
            if (mapped == null) {
                upstream.request(1);
            } else {
                downstream.onNext(mapped);
            }
        }

        @Override
        public void onError(Throwable failure) {
            if (!done) {
                done = true;
                downstream.onError(failure);
            }
        }

        @Override
        public void onComplete() {
            if (!done) {
                done = true;
                downstream.onComplete();
            }
        }

        @Override
        public void request(long n) {
            upstream.request(n);
        }

        @Override
        public void cancel() {
            done = true;
            upstream.cancel();
        }
    }

    private enum NoSubscription implements Subscription {
        INSTANCE;

        @Override
        public void request(long n) {
        }

        @Override
        public void cancel() {
        }
    }
}
