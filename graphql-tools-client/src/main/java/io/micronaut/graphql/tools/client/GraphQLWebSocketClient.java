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
package io.micronaut.graphql.tools.client;

import io.micronaut.http.MutableHttpRequest;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;

import java.util.function.Consumer;

/**
 * The low-level GraphQL client of subscriptions: it runs an operation over a WebSocket with the {@code graphql-transport-ws}
 * subprotocol and streams each result. Inject it with {@code @Inject @GraphQLClient("service-id") GraphQLWebSocketClient client}. The
 * service id reads {@code micronaut.http.services.<id>.*}, so discovery, load balancing, filters and TLS are those of the Micronaut
 * HTTP client, which must be the Netty client (the JDK client has no WebSocket support).
 *
 * <p>Each subscription has a connection of its own: the client opens a WebSocket, sends {@code connection_init} with the optional
 * payload, waits for {@code connection_ack}, sends {@code subscribe} and emits one {@link GraphQLResponse} for each {@code next}
 * message. The {@link Publisher} is cold, so each subscription of it opens a connection. It completes on {@code complete}, and
 * fails on {@code error} with a {@link io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException}. Cancelling the
 * subscription sends {@code complete} and closes the connection with the close code 1000. The client answers {@code ping} with
 * {@code pong}.</p>
 *
 * <p>A connection that fails ends the stream with an exception: a close with the code 4403 is a
 * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException}, a connection whose handshake or whose
 * {@code connection_ack} does not complete within {@code micronaut.graphql.tools.client.subscriptions.connection-ack-timeout} is a
 * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException}, a server that answers another
 * subprotocol is a {@link io.micronaut.graphql.tools.client.exceptions.GraphQLSubprotocolException}, and any other close code
 * (4400, 4401, 4408, 4409, 4429 and the rest) is a {@link io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException}
 * with the code. A connection error is a {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException}.</p>
 *
 * <p>The results are emitted on an event loop thread of the HTTP client, so a subscriber must not block. The client queues results
 * awaiting delivery, up to {@code micronaut.graphql.tools.client.subscriptions.max-pending-results} per subscription. If a result
 * arrives while that queue is already at its limit, the client discards queued results and fails the stream with a
 * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException}. A result already reserved for
 * {@code onNext} may finish first. It reconnects never, and it does not multiplex: a second subscription opens a second connection.</p>
 *
 * <p>The legacy {@code graphql-ws} subprotocol (the {@code subscriptions-transport-ws} protocol) is not supported.</p>
 *
 * @since 1.0.0
 */
public interface GraphQLWebSocketClient {

    /**
     * Subscribes to an operation.
     *
     * @param request the request; its document is usually a {@code subscription}
     * @param <D>     the type of the {@code data} of each result
     * @return a publisher of the results
     * @throws IllegalArgumentException when the request sets a {@link GraphQLRequest#getTimeout() timeout}: a subscription is a stream
     * with no end of its own, so it has no deadline
     */
    <D extends @Nullable Object> Publisher<GraphQLResponse<D>> subscribe(GraphQLRequest<D> request);

    /**
     * Subscribes to an operation and sends a payload with {@code connection_init}, for example the credentials of the client.
     *
     * @param request           the request
     * @param connectionPayload a bean that Micronaut Serialization can write, or a map; {@code null} sends {@code connection_init}
     *                          without a payload
     * @param <D>               the type of the {@code data} of each result
     * @return a publisher of the results
     * @throws IllegalArgumentException when the request sets a {@link GraphQLRequest#getTimeout() timeout}
     */
    <D extends @Nullable Object> Publisher<GraphQLResponse<D>> subscribe(GraphQLRequest<D> request, @Nullable Object connectionPayload);

    /**
     * Subscribes to an operation, sends a payload with {@code connection_init} and lets the customizer change the HTTP request of the
     * handshake, for example to add a header.
     *
     * @param request           the request
     * @param connectionPayload a bean that Micronaut Serialization can write, or a map; {@code null} for none
     * @param customizer        changes the handshake request, or {@code null} for none
     * @param <D>               the type of the {@code data} of each result
     * @return a publisher of the results
     * @throws IllegalArgumentException when the request sets a {@link GraphQLRequest#getTimeout() timeout}
     */
    <D extends @Nullable Object> Publisher<GraphQLResponse<D>> subscribe(GraphQLRequest<D> request, @Nullable Object connectionPayload,
                                                @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Subscribes to an operation that a descriptor describes. The {@code data} of each result is the value of the root field when the
     * operation selects one, as {@link OperationDescriptor#getResultType()} says.
     *
     * @param operation the operation
     * @param <V>       the type of the variables
     * @param <R>       the type of the result
     * @return a publisher of the results
     */
    <V extends @Nullable Object, R extends @Nullable Object> Publisher<GraphQLResponse<R>> subscribe(OperationDescriptor<V, R> operation);

    /**
     * Subscribes to an operation that a descriptor describes, and sends a payload with {@code connection_init}.
     *
     * @param operation         the operation
     * @param connectionPayload a bean that Micronaut Serialization can write, or a map; {@code null} for none
     * @param <V>               the type of the variables
     * @param <R>               the type of the result
     * @return a publisher of the results
     */
    <V extends @Nullable Object, R extends @Nullable Object> Publisher<GraphQLResponse<R>> subscribe(OperationDescriptor<V, R> operation, @Nullable Object connectionPayload);

    /**
     * Subscribes to an operation that a descriptor describes, sends a payload with {@code connection_init} and lets the customizer change
     * the HTTP request of the handshake.
     *
     * @param operation         the operation
     * @param connectionPayload a bean that Micronaut Serialization can write, or a map; {@code null} for none
     * @param customizer        changes the handshake request, or {@code null} for none
     * @param <V>               the type of the variables
     * @param <R>               the type of the result
     * @return a publisher of the results
     */
    <V extends @Nullable Object, R extends @Nullable Object> Publisher<GraphQLResponse<R>> subscribe(OperationDescriptor<V, R> operation, @Nullable Object connectionPayload,
                                                   @Nullable Consumer<MutableHttpRequest<?>> customizer);
}
