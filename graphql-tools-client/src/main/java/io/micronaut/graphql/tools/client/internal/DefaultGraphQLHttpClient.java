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
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLClientAttributes;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.GraphQLMediaTypes;
import io.micronaut.graphql.tools.client.GraphQLRequest;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.GraphQLSession;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.graphql.tools.client.internal.multipart.MultipartEncoder;
import io.micronaut.graphql.tools.client.internal.multipart.UploadScan;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.internal.serde.OperationRequest;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpMethod;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MediaType;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.simple.SimpleHttpRequest;
import org.reactivestreams.Publisher;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Sends the requests of {@link GraphQLHttpClient} over a Micronaut HTTP client. Its transport lifecycle is set by the caller that
 * creates this client.
 */
@Internal
public class DefaultGraphQLHttpClient implements GraphQLHttpClient {

    static final GraphQLClientObserver[] EMPTY_OBSERVERS = new GraphQLClientObserver[0];
    private static final Argument<byte[]> BYTES = Argument.of(byte[].class);
    private static final String NETTY_CLIENT = "io.micronaut.http.client.netty.DefaultHttpClient";

    private final HttpClient transport;
    private final boolean nettyRequests;
    private final GraphQLCodec codec;
    private final String endpoint;
    private final String path;
    private final CookieJar.Limits cookieLimits;
    private final GraphQLClientObserver[] observers;
    private final @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest;
    private final Map<String, String> defaultSessionHeaders;
    private final Clock sessionClock;
    private final boolean failOnErrorStatus;
    private final @Nullable SessionWebSockets webSockets;

    /**
     * Creates a client.
     *
     * @param transport the HTTP client of the registry, which this client never closes
     * @param codec     the codec of requests and responses
     * @param endpoint  the path of every request, relative to the path that the transport was created with; empty for that path itself
     * @param path      the path of the endpoint on the server, which the cookies of a session are matched against
     */
    public DefaultGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path) {
        this(transport, codec, endpoint, path, CookieJar.Limits.DEFAULT, EMPTY_OBSERVERS);
    }

    DefaultGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, GraphQLClientObserver[] observers) {
        this(transport, codec, endpoint, path, CookieJar.Limits.DEFAULT, observers);
    }

    DefaultGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, CookieJar.Limits cookieLimits) {
        this(transport, codec, endpoint, path, cookieLimits, EMPTY_OBSERVERS);
    }

    DefaultGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, CookieJar.Limits cookieLimits,
                             GraphQLClientObserver[] observers) {
        this(transport, codec, endpoint, path, cookieLimits, observers, null, Map.of(), Clock.systemUTC(), false, null);
    }

    DefaultGraphQLHttpClient(HttpClient transport, GraphQLCodec codec, String endpoint, String path, CookieJar.Limits cookieLimits,
                             GraphQLClientObserver[] observers, @Nullable Consumer<MutableHttpRequest<?>> clientWideRequest,
                             Map<String, String> defaultSessionHeaders, Clock sessionClock, boolean failOnErrorStatus,
                             @Nullable SessionWebSockets webSockets) {
        this.transport = transport;
        this.nettyRequests = isNettyClient(transport);
        this.codec = codec;
        this.endpoint = endpoint;
        this.path = path;
        this.cookieLimits = cookieLimits;
        this.observers = observers;
        this.clientWideRequest = clientWideRequest;
        this.defaultSessionHeaders = immutableHeaders(defaultSessionHeaders);
        this.sessionClock = Objects.requireNonNull(sessionClock, "sessionClock");
        this.failOnErrorStatus = failOnErrorStatus;
        this.webSockets = webSockets;
    }

    static GraphQLClientObserver[] snapshotObservers(Collection<GraphQLClientObserver> observers) {
        return observers.toArray(EMPTY_OBSERVERS);
    }

    @Override
    public GraphQLSession newSession() {
        return newSession(Map.of());
    }

    @Override
    public GraphQLSession newSession(Map<String, String> headers) {
        return newSession(headers, List.of());
    }

    @Override
    public GraphQLSession newSession(List<GraphQLSession.Cookie> cookies) {
        return newSession(Map.of(), cookies);
    }

    @Override
    public GraphQLSession newSession(Map<String, String> headers, List<GraphQLSession.Cookie> cookies) {
        Map<String, String> sessionHeaders = headers;
        if (defaultSessionHeaders.isEmpty()) {
            return new DefaultGraphQLSession(this, path, sessionHeaders, cookies, sessionClock, webSockets);
        }
        if (!headers.isEmpty()) {
            LinkedHashMap<String, String> merged = new LinkedHashMap<>(defaultSessionHeaders);
            headers.forEach((name, value) -> {
                if (name == null) {
                    throw new IllegalArgumentException("session headers must have names");
                }
                merged.keySet().removeIf(defaultName -> defaultName.equalsIgnoreCase(name));
                merged.put(name, value);
            });
            sessionHeaders = merged;
        } else {
            sessionHeaders = defaultSessionHeaders;
        }
        return new DefaultGraphQLSession(this, path, sessionHeaders, cookies, sessionClock, webSockets);
    }

    static Map<String, String> immutableHeaders(Map<String, String> headers) {
        Objects.requireNonNull(headers, "sessionHeaders must not be null");
        LinkedHashMap<String, String> copy = new LinkedHashMap<>();
        headers.forEach((name, value) -> {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("sessionHeaders must contain non-empty header names");
            }
            if (value == null) {
                throw new IllegalArgumentException("sessionHeaders must not contain null values");
            }
            copy.put(name, value);
        });
        return Collections.unmodifiableMap(copy);
    }

    final CookieJar.Limits cookieLimits() {
        return cookieLimits;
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
        return call(request, customizer);
    }

    @Override
    public <D> GraphQLResponse<D> executeBlocking(GraphQLRequest<D> request) {
        return executeBlocking(request, null);
    }

    @Override
    public <D> GraphQLResponse<D> executeBlocking(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        requireBlockingAllowed();
        return await(call(request, customizer));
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
        return call(operation, customizer, null);
    }

    @Override
    public <V, R> GraphQLResponse<R> executeBlocking(OperationDescriptor<V, R> operation) {
        return executeBlocking(operation, null);
    }

    @Override
    public <V, R> GraphQLResponse<R> executeBlocking(OperationDescriptor<V, R> operation, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        requireBlockingAllowed();
        return await(call(operation, customizer, null));
    }

    /**
     * Sends the call of a declarative client.
     *
     * @param request    the call
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param unwrap     whether the {@code data} is an object with one root field and the result is the value of that field
     * @param outcome    what the result is
     * @param timeoutNanos the deadline of the call in nanoseconds, or {@code 0} for none
     * @param <R>        the type of the result
     * @return a future of the result, which holds every failure, including a request that cannot be sent
     */
    public <R> CompletableFuture<R> executeOperation(OperationRequest request, @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                                     boolean unwrap, Outcome outcome, long timeoutNanos) {
        try {
            requireOpen();
            return send(build(request), customizer, request.responseType(), unwrap, outcome, request.operationName(), request.operationType(), null,
                    timeoutNanos);
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Sends the call of a declarative client and waits for the result.
     *
     * @param request    the call
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param unwrap     whether the {@code data} is an object with one root field and the result is the value of that field
     * @param outcome    what the result is
     * @param timeoutNanos the deadline of the call in nanoseconds, or {@code 0} for none
     * @param <R>        the type of the result
     * @return the result
     */
    public <R> R executeOperationBlocking(OperationRequest request, @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                          boolean unwrap, Outcome outcome, long timeoutNanos) {
        requireBlockingAllowed();
        return await(this.<R>executeOperation(request, customizer, unwrap, outcome, timeoutNanos));
    }

    static void requireBlockingAllowed() {
        if (EventLoops.isEventLoopThread()) {
            throw new GraphQLClientException(GraphQLClientException.BLOCKING_ON_EVENT_LOOP,
                    "A blocking call on an event loop thread would stall it; use execute or executeAsync, or call from another thread");
        }
    }

    /**
     * Waits for the future on the calling thread. The wait is a latch, not {@code CompletableFuture.get()}: on a {@code ForkJoinPool}
     * worker {@code get()} waits through {@code ForkJoinPool.managedBlock}, which makes the pool add threads, so a pool of parallelism N
     * would run more than N blocking calls at once. A latch parks the thread and the pool does not compensate for it.
     *
     * @param future the future to wait for
     * @param <R>    the type of the result
     * @return the result of the future
     */
    static <R> R await(CompletableFuture<R> future) {
        CountDownLatch done = new CountDownLatch(1);
        future.whenComplete((value, failure) -> done.countDown());
        try {
            done.await();
            // the future is complete, so get() returns or throws at once and does not wait
            return future.get();
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new GraphQLTransportException("The call was interrupted", GraphQLTransportException.NO_STATUS, null, false, e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new GraphQLTransportException("The call failed: " + cause, GraphQLTransportException.NO_STATUS, null, false, cause);
        }
    }

    final <D> CompletableFuture<GraphQLResponse<D>> executeObserved(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                                              Consumer<HttpHeaders> observer) {
        return call(request, customizer, observer);
    }

    private <D> CompletableFuture<GraphQLResponse<D>> call(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer) {
        return call(request, customizer, null);
    }

    private <D> CompletableFuture<GraphQLResponse<D>> call(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                                           @Nullable Consumer<HttpHeaders> observer) {
        try {
            requireOpen();
            Duration timeout = request.getTimeout();
            return send(build(request), customizer, codec.responseType(request.getDataType(), false), false, Outcome.RESPONSE,
                    request.getOperationName(), request.getOperationType(), observer, timeout == null ? 0 : Deadlines.nanos(timeout));
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    final <V, R> CompletableFuture<GraphQLResponse<R>> call(OperationDescriptor<V, R> operation, @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                                      @Nullable Consumer<HttpHeaders> observer) {
        try {
            requireOpen();
            boolean unwrap = operation.getRootField() != null;
            return send(build(operation), customizer, codec.responseType(operation.getResultType(), unwrap), unwrap, Outcome.RESPONSE,
                    operation.getName(), operation.getKind(), observer, 0);
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private <R> CompletableFuture<R> send(MutableHttpRequest<?> http, @Nullable Consumer<MutableHttpRequest<?>> customizer,
                                          Argument<?> responseType, boolean unwrap, Outcome outcome, @Nullable String operationName,
                                          OperationType operationType,
                                          @Nullable Consumer<HttpHeaders> responseHeadersObserver, long timeoutNanos) {
        requireOpen();
        long deadline = timeoutNanos;
        if (clientWideRequest != null || customizer != null) {
            long clientDefault = 0;
            if (clientWideRequest != null) {
                clientWideRequest.accept(http);
                clientDefault = takeTimeout(http);
            }
            if (customizer != null) {
                customizer.accept(http);
            }
            http.setAttribute(GraphQLClientAttributes.OPERATION_NAME, operationName);
            http.setAttribute(GraphQLClientAttributes.OPERATION_TYPE, operationType);
            long perCall = readTimeout(http);
            if (perCall > 0) {
                deadline = perCall;
            } else if (deadline == 0) {
                deadline = clientDefault;
            }
        }
        GraphQLClientObserver[] activeObservers = observers;
        Call<R> call = activeObservers.length == 0
                ? new Call<>(codec, responseType, unwrap, failOnErrorStatus, outcome, responseHeadersObserver)
                : new ObservedCall<>(codec, responseType, unwrap, failOnErrorStatus, outcome, responseHeadersObserver, activeObservers, operationName,
                        operationType);
        CompletableFuture<R> result = call.resultFuture();
        if (deadline > 0) {
            Deadlines.arm(call, result, deadline);
        }
        try {
            Publisher<HttpResponse<byte[]>> exchange = transport.exchange(http, BYTES, BYTES);
            exchange.subscribe(call);
        } catch (Throwable failure) {
            call.failSynchronously(failure);
            if (failure instanceof Error error) {
                throw error;
            }
        }
        return result;
    }

    /**
     * Reads the {@link GraphQLClientAttributes#TIMEOUT} attribute of a request.
     *
     * @return the deadline in nanoseconds, or 0 when the attribute is not set
     * @throws IllegalArgumentException when the value is not a positive {@link Duration}
     */
    private static long readTimeout(MutableHttpRequest<?> http) {
        Object value = http.getAttribute(GraphQLClientAttributes.TIMEOUT).orElse(null);
        if (value == null) {
            return 0;
        }
        if (value instanceof Duration timeout) {
            return Deadlines.nanos(timeout);
        }
        throw new IllegalArgumentException("The request attribute " + GraphQLClientAttributes.TIMEOUT + " must be a java.time.Duration, not "
                + value.getClass().getName());
    }

    /**
     * Reads the {@link GraphQLClientAttributes#TIMEOUT} attribute that the client-wide customizer set, and removes it, so that a
     * customizer of the call is the only step that can set it again and the call can tell the two apart.
     */
    private static long takeTimeout(MutableHttpRequest<?> http) {
        long timeout = readTimeout(http);
        if (timeout > 0) {
            http.removeAttribute(GraphQLClientAttributes.TIMEOUT, Object.class);
        }
        return timeout;
    }

    /**
     * Refuses a call that must not be sent. Every call of this client and of its sessions passes through {@link #send} on its way to the
     * transport, and {@code send} runs this as a backstop, and each caller runs it before it encodes the request, so a closed client neither
     * reads an upload stream nor rejects a subscription first; the callers of {@code send} turn a throw into a failed future, so an
     * asynchronous or reactive call fails with it and a blocking call throws it. This client accepts every call; a client of the registry
     * overrides it to refuse the calls that come after its application context is closed.
     *
     * @throws IllegalStateException when this client is closed
     */
    void requireOpen() {
    }

    private MutableHttpRequest<?> build(GraphQLRequest<?> request) {
        OperationType type = request.getOperationType();
        requireHttp(type);
        MutableHttpRequest<?> http;
        if (request.getHttpMethod() == HttpMethod.GET) {
            http = get(queryUri(request.getDocument(), request.getOperationName(), json(request.getVariables()),
                    json(request.getExtensions())));
        } else {
            http = post(() -> codec.encode(request));
        }
        return decorate(http, request.getOperationName(), type);
    }

    private MutableHttpRequest<?> build(OperationRequest request) {
        requireHttp(request.operationType());
        MutableHttpRequest<?> http;
        if (request.httpMethod() == HttpMethod.GET) {
            http = get(queryUri(request.document(), request.operationName(),
                    request.variableNames().length == 0 ? null : codec.encodeVariables(request), null));
        } else {
            http = post(() -> codec.encode(request));
        }
        return decorate(http, request.operationName(), request.operationType());
    }

    private MutableHttpRequest<?> build(OperationDescriptor<?, ?> operation) {
        requireHttp(operation.getKind());
        MutableHttpRequest<?> http = post(() -> codec.encode(operation));
        return decorate(http, operation.getName(), operation.getKind());
    }

    /**
     * Makes a POST request. A body without a file is the JSON body, as it always was; a body that holds an {@link io.micronaut.graphql.tools.client.Upload}
     * is the multipart request of the GraphQL multipart request specification.
     */
    private MutableHttpRequest<?> post(Supplier<byte[]> encoding) {
        try (UploadScan scan = UploadScan.open()) {
            byte[] json = encoding.get();
            if (scan.isEmpty()) {
                return post(json).contentType(MediaType.APPLICATION_JSON_TYPE);
            }
            return post(MultipartEncoder.body(codec, json, scan)).contentType(MediaType.MULTIPART_FORM_DATA_TYPE);
        }
    }

    /*
     * The request types. The static factories of HttpRequest hand out the request type of the first HTTP client on the classpath,
     * which is the Netty request when the Netty client is there. The Netty transport gets that request, as it always did. Any other
     * transport gets a SimpleHttpRequest: the JDK transport reads the cookies of a request through HttpRequest.getCookies(), which
     * the Netty request does not implement, so a Netty request failed every call there.
     */
    private MutableHttpRequest<?> get(String uri) {
        return nettyRequests ? HttpRequest.GET(uri) : new SimpleHttpRequest<>(HttpMethod.GET, uri, null);
    }

    private <B> MutableHttpRequest<B> post(B body) {
        return nettyRequests ? HttpRequest.POST(endpoint, body) : new SimpleHttpRequest<>(HttpMethod.POST, endpoint, body);
    }

    /**
     * Whether the transport is the Netty client or a subclass of it, by class name: the module does not depend on the Netty client,
     * and a native image cannot load a class by name that nothing registers for reflection.
     *
     * @param transport the HTTP client
     * @return whether the client gets the Netty request
     */
    static boolean isNettyClient(HttpClient transport) {
        for (Class<?> type = transport.getClass(); type != null; type = type.getSuperclass()) {
            if (NETTY_CLIENT.equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    private static void requireHttp(OperationType type) {
        if (type == OperationType.SUBSCRIPTION) {
            throw new IllegalArgumentException("A subscription cannot be sent as an HTTP request and response; it needs the subscription transport");
        }
    }

    private static MutableHttpRequest<?> decorate(MutableHttpRequest<?> http, @Nullable String operationName, OperationType type) {
        http.getHeaders().set(HttpHeaders.ACCEPT, GraphQLMediaTypes.ACCEPT);
        if (operationName != null) {
            http.setAttribute(GraphQLClientAttributes.OPERATION_NAME, operationName);
        }
        http.setAttribute(GraphQLClientAttributes.OPERATION_TYPE, type);
        return http;
    }

    private String json(Map<String, Object> value) {
        return value.isEmpty() ? null : codec.encodeValue(value);
    }

    private String queryUri(String document, @Nullable String operationName, @Nullable String variables, @Nullable String extensions) {
        // the endpoint may have a query string of its own, which the parameters are added to
        StringBuilder query = new StringBuilder(endpoint.length() + document.length() + 32).append(endpoint)
                .append(endpoint.indexOf('?') < 0 ? '?' : '&').append("query=");
        encode(query, document);
        if (operationName != null) {
            encode(query.append("&operationName="), operationName);
        }
        if (variables != null) {
            encode(query.append("&variables="), variables);
        }
        if (extensions != null) {
            encode(query.append("&extensions="), extensions);
        }
        return query.toString();
    }

    private static void encode(StringBuilder query, String value) {
        query.append(URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"));
    }
}
