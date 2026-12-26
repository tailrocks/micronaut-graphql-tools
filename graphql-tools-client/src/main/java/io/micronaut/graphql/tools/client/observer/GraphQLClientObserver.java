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
package io.micronaut.graphql.tools.client.observer;

import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.http.HttpHeaders;

/**
 * Observes the HTTP query and mutation calls of a GraphQL client: one {@link #start} and one {@link #end} for each call, and in
 * between the HTTP response when the server sent one. Subscriptions and the calls of the WebSocket client are not observed, and
 * neither is a call that does not reach the HTTP exchange: a call on a closed client, or one whose request customizer throws, fails
 * without a {@link #start} and without an {@link #end}. Register one with
 * {@code GraphQLHttpClient.Builder#observer(GraphQLClientObserver)}, or declare a bean of this type, which every injected client,
 * every declarative client and every client of the registry reports to. The metrics of the Micrometer module are such a bean.
 *
 * <p>The call of one observer is isolated from the others and from the call itself: a {@link RuntimeException} that a method throws
 * is logged and ignored. An {@link Error} is not caught: from {@link #start} it propagates to the caller of the client, the call is
 * not sent, and the observers that had already started get no {@link #end}; from {@link #responseReceived} it fails the call, which
 * still ends with {@link GraphQLClientOutcome#ERROR}. An implementation is shared by every call of the client, so it keeps no
 * per-call state of its own: the token that {@link #start} returns carries it to the other two methods, and {@link #end} carries
 * neither the HTTP status nor the cause of a failure, so an observer that needs the status keeps it in its token when
 * {@link #responseReceived} sees it.</p>
 *
 * <p>The order of one call is {@link #start}, then {@link #responseReceived} at most once, then {@link #end} once. A call that is
 * cancelled, or whose future is completed from outside, ends with {@link GraphQLClientOutcome#ERROR}, and a response that arrives
 * after that is not reported.</p>
 *
 * <p>The three methods of one call never overlap, and each happens before the next even when they run on different threads, so the
 * token needs no synchronization of its own for one call. Different calls do overlap.</p>
 *
 * <p>{@link #start} runs on the thread that makes the call, before the HTTP exchange. {@link #responseReceived} and {@link #end} run
 * on the thread that completes the call, which is usually an event loop thread of the HTTP client, so they must not block. The
 * {@link #end} of a call that is cancelled runs on the thread that cancels it. When the call is cancelled, or completed from outside,
 * while {@link #responseReceived} is running on another thread, the future of the call is already done, the other thread does not
 * wait, and {@link #end} runs on the reporting thread right after {@link #responseReceived} returns.</p>
 *
 * <p>The type is experimental: {@link #end} reports neither the cause of a failure nor which attempt of a call it was, and the
 * methods may change to carry them.</p>
 *
 * @since 2.0.0
 */
@Experimental
public interface GraphQLClientObserver {

    /**
     * Called immediately before the HTTP exchange starts.
     *
     * @param operationName the operation name, or {@code null} for an anonymous operation
     * @param operationType the operation type
     * @return a token that the other methods receive for this call, never {@code null}
     */
    Object start(@Nullable String operationName, OperationType operationType);

    /**
     * Called when the server answered with an HTTP response, whatever its status: a 2xx, a 4xx or a 5xx response is reported before
     * the call classifies it, so the headers of a response that the call turns into an exception, or that carries GraphQL errors, are
     * visible here too (for example {@code Retry-After}, or a CSRF token). It is called after the response body was read in full,
     * not when the first byte arrives. It is not called when the call fails before a response arrives, such as a connection error or a
     * timeout. A call that times out can still report a response that arrived just before the deadline won: the call still ends as a
     * timeout. The default does nothing.
     *
     * @param token   the value that {@link #start} returned for this call
     * @param status  the HTTP status code of the response
     * @param headers the headers of the response
     */
    default void responseReceived(Object token, int status, HttpHeaders headers) {
    }

    /**
     * Called once when the call returns a response, fails or is cancelled.
     *
     * @param token         the value that {@link #start} returned for this call
     * @param operationName the operation name, or {@code null} for an anonymous operation
     * @param operationType the operation type
     * @param outcome       how the call ended
     */
    void end(Object token, @Nullable String operationName, OperationType operationType, GraphQLClientOutcome outcome);
}
