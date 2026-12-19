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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.GraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.MutableHttpRequest;
import org.reactivestreams.Publisher;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * A {@link GraphQLSession} over a client of the registry: it adds its headers and the matching cookies to each request, and stores the
 * cookies of each response before the call completes. The headers are one immutable value that a change replaces, so a call reads them
 * once, with no lock, and keeps what it read.
 */
@Internal
public final class DefaultGraphQLSession implements GraphQLSession {

    private final DefaultGraphQLHttpClient client;
    private final String path;
    private final Object headersLock = new Object();
    private final CookieJar jar;
    private final @Nullable SessionWebSockets webSockets;
    private volatile SessionHeaders headers;

    /**
     * Creates a session.
     *
     * @param client  the client that sends the requests
     * @param path    the path of the endpoint on the server
     * @param headers the headers that the session starts with
     * @param cookies the cookies to start with
     * @param clock   the clock that the expiry of a cookie is measured with
     * @param webSockets the WebSocket transport of the client, or {@code null} for a client that has none
     */
    public DefaultGraphQLSession(DefaultGraphQLHttpClient client, String path, Map<String, String> headers, List<Cookie> cookies,
                                 Clock clock, @Nullable SessionWebSockets webSockets) {
        this.client = client;
        this.path = path;
        this.headers = SessionHeaders.of(headers);
        this.jar = new CookieJar(clock, client.cookieLimits());
        this.jar.seed(cookies);
        this.webSockets = webSockets;
    }

    @Override
    public void setHeader(String name, @Nullable String value) {
        HeaderRules.requireName(name, HeaderRules.SESSION);
        if (value != null) {
            HeaderRules.requireValue(name, value);
        }
        synchronized (headersLock) {
            headers = value == null ? headers.without(name) : headers.with(name, value);
        }
    }

    @Override
    public Map<String, String> getHeaders() {
        return headers.asMap();
    }

    @Override
    public @Nullable String cookieHeader() {
        return jar.header(path);
    }

    @Override
    public GraphQLWebSocketClient webSocket() {
        if (webSockets == null) {
            throw noWebSocketTransport();
        }
        return webSockets.bind(this::handshake);
    }

    static IllegalStateException noWebSocketTransport() {
        return new IllegalStateException("This client has no WebSocket transport: a session opens a WebSocket only on a client that the "
                + "container creates (inject it with @GraphQLClient) with the Micronaut WebSocket client and the Netty HTTP client on the "
                + "class path");
    }

    @Override
    public List<Cookie> getCookies() {
        return jar.snapshot();
    }

    @Override
    public void clearCookies() {
        jar.clear();
    }

    @Override
    public void addCookie(Cookie cookie) {
        jar.add(cookie);
    }

    @Override
    public void removeCookie(String name) {
        jar.remove(name);
    }

    @Override
    public void removeCookie(String name, @Nullable String path) {
        jar.remove(name, path);
    }

    @Override
    public GraphQLSession newSession() {
        return client.newSession(Map.of());
    }

    @Override
    public GraphQLSession newSession(Map<String, String> headers) {
        return client.newSession(headers);
    }

    @Override
    public GraphQLSession newSession(List<Cookie> cookies) {
        return client.newSession(cookies);
    }

    @Override
    public GraphQLSession newSession(Map<String, String> headers, List<Cookie> cookies) {
        return client.newSession(headers, cookies);
    }

    @Override
    public <D> Publisher<GraphQLResponse<D>> execute(GraphQLRequest<D> request) {
        return execute(request, null);
    }

    @Override
    public <D> Publisher<GraphQLResponse<D>> execute(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        return Publishers.fromCompletableFuture(() -> executeAsync(request, customizer));
    }

    @Override
    public <D> CompletableFuture<GraphQLResponse<D>> executeAsync(GraphQLRequest<D> request) {
        return executeAsync(request, null);
    }

    @Override
    public <D> CompletableFuture<GraphQLResponse<D>> executeAsync(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        return client.executeObserved(request, session(customizer), this::store);
    }

    @Override
    public <D> GraphQLResponse<D> executeBlocking(GraphQLRequest<D> request) {
        return executeBlocking(request, null);
    }

    @Override
    public <D> GraphQLResponse<D> executeBlocking(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        DefaultGraphQLHttpClient.requireBlockingAllowed();
        return DefaultGraphQLHttpClient.await(executeAsync(request, customizer));
    }

    @Override
    public <V, R> Publisher<GraphQLResponse<R>> execute(OperationDescriptor<V, R> operation) {
        return execute(operation, null);
    }

    @Override
    public <V, R> Publisher<GraphQLResponse<R>> execute(OperationDescriptor<V, R> operation, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        return Publishers.fromCompletableFuture(() -> executeAsync(operation, customizer));
    }

    @Override
    public <V, R> CompletableFuture<GraphQLResponse<R>> executeAsync(OperationDescriptor<V, R> operation) {
        return executeAsync(operation, null);
    }

    @Override
    public <V, R> CompletableFuture<GraphQLResponse<R>> executeAsync(OperationDescriptor<V, R> operation,
                                                                     @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        return client.call(operation, session(customizer), this::store);
    }

    @Override
    public <V, R> GraphQLResponse<R> executeBlocking(OperationDescriptor<V, R> operation) {
        return executeBlocking(operation, null);
    }

    @Override
    public <V, R> GraphQLResponse<R> executeBlocking(OperationDescriptor<V, R> operation, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        DefaultGraphQLHttpClient.requireBlockingAllowed();
        return DefaultGraphQLHttpClient.await(executeAsync(operation, customizer));
    }

    private Consumer<MutableHttpRequest<?>> session(@Nullable Consumer<MutableHttpRequest<?>> customizer) {
        SessionHeaders snapshot = headers;
        return http -> {
            snapshot.applyTo(http.getHeaders());
            String cookie = jar.header(path);
            if (cookie != null) {
                http.getHeaders().set(HttpHeaders.COOKIE, cookie);
            }
            if (customizer != null) {
                customizer.accept(http);
            }
        };
    }

    private void handshake(MutableHttpRequest<?> http, String serverPath) {
        headers.applyTo(http.getHeaders());
        String cookie = jar.header(serverPath);
        if (cookie != null) {
            http.getHeaders().set(HttpHeaders.COOKIE, cookie);
        }
    }

    private void store(HttpHeaders responseHeaders) {
        List<String> setCookies = responseHeaders.getAll(HttpHeaders.SET_COOKIE);
        if (!setCookies.isEmpty()) {
            jar.store(setCookies, path);
        }
    }
}
