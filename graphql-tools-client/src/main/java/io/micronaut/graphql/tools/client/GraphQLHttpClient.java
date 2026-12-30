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

import io.micronaut.graphql.tools.client.internal.DefaultGraphQLHttpClientBuilder;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.serde.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The low-level GraphQL client: it sends a {@link GraphQLRequest} to a GraphQL server over HTTP and returns the
 * {@link GraphQLResponse}. Inject it with {@code @Inject @GraphQLClient("service-id") GraphQLHttpClient client}. The service id
 * reads {@code micronaut.http.services.<id>.*}, so discovery, load balancing, filters, timeouts and TLS are those of the Micronaut
 * HTTP client.
 *
 * <p>A request is sent with POST, a JSON body and an {@code Accept} header that prefers
 * {@code application/graphql-response+json}, or with GET for a query that asks for it. The response is classified by its status
 * and body: a 2xx response with a GraphQL body and a 4xx or 5xx response with a well-formed GraphQL body are a
 * {@link GraphQLResponse}; any other response, and every 404, is a {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException}, as are a timeout and a
 * connection error.</p>
 *
 * <p>An {@link OperationDescriptor}, such as a request class that the code generator writes, is sent with the same variants: its
 * document and variables are the request, and the {@code data} of the response is decoded as its result. The response carries the
 * HTTP status and headers in {@link GraphQLResponse#httpResponse()}.</p>
 *
 * <p>The reactive and the {@link CompletableFuture} variants complete on the event loop of the HTTP client, so a continuation must
 * not block. The blocking variant fails with {@link io.micronaut.graphql.tools.client.exceptions.GraphQLClientException#BLOCKING_ON_EVENT_LOOP} on an event loop thread.</p>
 *
 * <p>The variants that return a {@link Publisher} or a {@link CompletableFuture} report every failure through it. A
 * {@link Publisher} is cold: it sends the request on each subscription, and it emits one response.</p>
 *
 * @since 1.0.0
 */
public interface GraphQLHttpClient {

    /**
     * Starts a builder for a client that does not need an {@code ApplicationContext}. A client built without
     * {@link Builder#objectMapper(ObjectMapper)} creates the mapper itself, from the packages of the generated code.
     *
     * @return a builder
     */
    static Builder builder() {
        return new DefaultGraphQLHttpClientBuilder();
    }

    /**
     * Sends a request.
     *
     * @param request the request
     * @param <D>     the type of the {@code data}
     * @return a publisher of the response
     */
    <D extends @Nullable Object> Publisher<GraphQLResponse<D>> execute(GraphQLRequest<D> request);

    /**
     * Sends a request that the customizer changes before it is sent, for example to add a header.
     *
     * @param request    the request
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param <D>        the type of the {@code data}
     * @return a publisher of the response
     */
    <D extends @Nullable Object> Publisher<GraphQLResponse<D>> execute(GraphQLRequest<D> request,
                                                                       @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Sends a request.
     *
     * @param request the request
     * @param <D>     the type of the {@code data}
     * @return a future of the response
     */
    <D extends @Nullable Object> CompletableFuture<GraphQLResponse<D>> executeAsync(GraphQLRequest<D> request);

    /**
     * Sends a request that the customizer changes before it is sent.
     *
     * @param request    the request
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param <D>        the type of the {@code data}
     * @return a future of the response; cancelling it cancels the call
     */
    <D extends @Nullable Object> CompletableFuture<GraphQLResponse<D>> executeAsync(GraphQLRequest<D> request,
                                                                                    @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Sends a request and waits for the response.
     *
     * @param request the request
     * @param <D>     the type of the {@code data}
     * @return the response
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException when the call fails below GraphQL
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException when the response cannot be decoded, or the call is made on an event loop thread
     */
    <D extends @Nullable Object> GraphQLResponse<D> executeBlocking(GraphQLRequest<D> request);

    /**
     * Sends a request that the customizer changes before it is sent, and waits for the response.
     *
     * @param request    the request
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param <D>        the type of the {@code data}
     * @return the response
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException when the call fails below GraphQL
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException when the response cannot be decoded, or the call is made on an event loop thread
     */
    <D extends @Nullable Object> GraphQLResponse<D> executeBlocking(GraphQLRequest<D> request, @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Sends an operation that a descriptor describes, with POST, and returns the response. The {@code data} of the response is the
     * result of the operation, that is the value of its root field when it selects one, as {@link OperationDescriptor#getResultType()} says.
     * A subscription is not sent over HTTP: the call fails with an {@link IllegalArgumentException}.
     *
     * @param operation the operation
     * @param <V>       the type of the variables
     * @param <R>       the type of the result
     * @return a publisher of the response
     */
    <V extends @Nullable Object, R extends @Nullable Object> Publisher<GraphQLResponse<R>> execute(OperationDescriptor<V, R> operation);

    /**
     * Sends an operation that the customizer changes before it is sent, for example to add a header.
     *
     * @param operation  the operation
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param <V>        the type of the variables
     * @param <R>        the type of the result
     * @return a publisher of the response
     */
    <V extends @Nullable Object, R extends @Nullable Object> Publisher<GraphQLResponse<R>> execute(OperationDescriptor<V, R> operation,
                                                                                                   @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Sends an operation that a descriptor describes.
     *
     * @param operation the operation
     * @param <V>       the type of the variables
     * @param <R>       the type of the result
     * @return a future of the response
     */
    <V extends @Nullable Object, R extends @Nullable Object> CompletableFuture<GraphQLResponse<R>> executeAsync(OperationDescriptor<V, R> operation);

    /**
     * Sends an operation that the customizer changes before it is sent.
     *
     * @param operation  the operation
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param <V>        the type of the variables
     * @param <R>        the type of the result
     * @return a future of the response; cancelling it cancels the call
     */
    <V extends @Nullable Object, R extends @Nullable Object> CompletableFuture<GraphQLResponse<R>> executeAsync(OperationDescriptor<V, R> operation,
                                                                                                                @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Sends an operation that a descriptor describes and waits for the response.
     *
     * @param operation the operation
     * @param <V>       the type of the variables
     * @param <R>       the type of the result
     * @return the response
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException when the call fails below GraphQL
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException when the response cannot be decoded, or the call is made on an event loop thread
     * @throws IllegalArgumentException when the operation is a subscription
     */
    <V extends @Nullable Object, R extends @Nullable Object> GraphQLResponse<R> executeBlocking(OperationDescriptor<V, R> operation);

    /**
     * Sends an operation that the customizer changes before it is sent, and waits for the response.
     *
     * @param operation  the operation
     * @param customizer changes the HTTP request, or {@code null} for none
     * @param <V>        the type of the variables
     * @param <R>        the type of the result
     * @return the response
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException when the call fails below GraphQL
     * @throws io.micronaut.graphql.tools.client.exceptions.GraphQLClientException when the response cannot be decoded, or the call is made on an event loop thread
     * @throws IllegalArgumentException when the operation is a subscription
     */
    <V extends @Nullable Object, R extends @Nullable Object> GraphQLResponse<R> executeBlocking(OperationDescriptor<V, R> operation,
                                                                                                @Nullable Consumer<MutableHttpRequest<?>> customizer);

    /**
     * Starts a session: a {@link GraphQLSession} that keeps the cookies that the responses set and replays them on its next calls. This
     * client keeps no cookies, because every caller shares it.
     *
     * @return a new session with an empty cookie jar
     */
    GraphQLSession newSession();

    /**
     * Starts a session that also sends the given headers on its calls, as the headers it starts with; {@link GraphQLSession#setHeader}
     * changes them later.
     *
     * @param headers the headers to send, by name
     * @return a new session with an empty cookie jar
     */
    GraphQLSession newSession(Map<String, String> headers);

    /**
     * Starts a session that already holds the given cookies, for a caller that must begin authenticated or tagged. The cookies are sent
     * on the first call, a cookie that a response sets under the same name and path replaces the seeded one, and a session started this
     * way shares nothing with any other session.
     *
     * @param cookies the cookies to start with, see {@link GraphQLSession.Cookie#of(String, String)}
     * @return a new session that holds a copy of the cookies
     * @throws IllegalArgumentException when a cookie has an empty name, a name or value that is not valid in a {@code Cookie} header, or a path
     *                                  that does not start with {@code /}
     * @since 1.0.0
     */
    GraphQLSession newSession(List<GraphQLSession.Cookie> cookies);

    /**
     * Starts a session that sends the given headers on its calls, as the headers it starts with, and already holds the given cookies.
     *
     * @param headers the headers to send, by name
     * @param cookies the cookies to start with
     * @return a new session that holds a copy of the cookies
     * @throws IllegalArgumentException when a cookie is not valid, see {@link #newSession(List)}
     * @since 1.0.0
     */
    GraphQLSession newSession(Map<String, String> headers, List<GraphQLSession.Cookie> cookies);

    /**
     * Builds a client with an explicit endpoint and Micronaut Serialization mapper.
     */
    interface Builder {

        /**
         * Sets the absolute HTTP or HTTPS endpoint URI. The URI must have a host and must not have a query or fragment.
         *
         * @param endpoint the endpoint
         * @return this builder
         */
        Builder endpoint(URI endpoint);

        /**
         * Sets the Micronaut Serialization mapper used to encode requests and decode responses. The caller owns it: the client never
         * closes it. Without it, {@link #build()} creates a mapper that the client owns (see {@link #modelPackages(String...)}), so
         * set it only when you need a mapper of your own, for example one with other packages or properties. It cannot be combined with
         * {@link #modelPackages(String...)}.
         *
         * @param objectMapper the mapper
         * @return this builder
         */
        Builder objectMapper(ObjectMapper objectMapper);

        /**
         * Lists the packages of the models that the client decodes, instead of the packages that the code generator stamped on the class
         * path. Without {@link #objectMapper(ObjectMapper)}, {@link #build()} creates one mapper limited to the package of this client
         * and these packages, and the client closes it with {@link Managed#close()}. Without this method, {@link #build()} reads the
         * stamp {@code META-INF/micronaut-graphql-tools/codegen.properties} of every generated module that the context class loader
         * of the calling thread sees, and uses the packages that they name; it fails when none names a package. The packages are
         * checked when this method is called. Calling it again replaces the list.
         *
         * <p>Each entry selects the bean definitions of the mapper by name prefix, as Micronaut Serialization filters them, so an entry
         * that equals the root package of an application brings in every bean under it. Name the package of the models itself, not a
         * package above it.</p>
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it. {@link #build()} fails with an {@link IllegalStateException} when
         * {@link #objectMapper(ObjectMapper)} is also set.</p>
         *
         * @param packages the packages of the generated models, one or more
         * @return this builder
         * @throws IllegalArgumentException      when there is no package or a name is not a package name
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder modelPackages(String... packages) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support modelPackages");
        }

        /**
         * Sets an HTTP client whose lifecycle remains with the caller. It must not have a client context-path prefix, so requests
         * reach the exact endpoint URI.
         *
         * <p>The builder does not change a client that it is given. A client that follows redirects sends the request again, with its
         * headers, to the host that a redirect names, so create it with {@code followRedirects} off. The client that the builder creates
         * itself follows no redirect (see {@link #build()}).</p>
         *
         * @param httpClient the borrowed HTTP client
         * @return this builder
         */
        Builder httpClient(HttpClient httpClient);

        /**
         * Sets headers that each new session sends by default. Headers supplied to {@link GraphQLHttpClient#newSession(Map)} override
         * these defaults case-insensitively. A session header wins over a client-wide {@link #header(String, String)} of the same name.
         *
         * @param headers default session headers
         * @return this builder
         */
        Builder sessionHeaders(Map<String, String> headers);

        /**
         * Sets the clock used to measure session cookie expiry.
         *
         * @param clock the clock
         * @return this builder
         */
        Builder sessionClock(Clock clock);

        /**
         * Sets whether a 4xx or 5xx response, other than 404, whose body is a GraphQL response fails the call with a
         * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException} instead of being returned as a
         * {@link GraphQLResponse}. The default is {@code false}. Every other response is classified as before.
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param failOnErrorStatus whether to fail on an error status
         * @return this builder
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 1.0.0
         */
        default Builder failOnErrorStatus(boolean failOnErrorStatus) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support failOnErrorStatus");
        }

        /**
         * Adds a header that the client sends on every call, with or without a session. Calling it again with the same name, regardless
         * of case, replaces the earlier value.
         *
         * <p>A header that a session sets with the same name wins over this one, and a header that the customizer of a call sets wins over
         * both: the order of one request is the client-wide headers, then {@link #requestCustomizer(Consumer)}, then the headers and the
         * cookies of the session, then the customizer of the call. The client sets a header with replace semantics, so the header of
         * a later step of the same name replaces this one; a customizer that adds a value with {@code MutableHttpRequest#header}
         * instead of replacing it sends both values. The {@code Accept} header that the client sets is replaced the same way.</p>
         *
         * <p>{@code Content-Type} and {@code Cookie} (in any case) are rejected: the client sets {@code Content-Type} for the body of
         * each call, and the cookie jar of a session owns {@code Cookie}. Framing headers such as {@code Host}, {@code Content-Length}
         * and {@code Transfer-Encoding} are not checked: they belong to the transport and to the body of each call, so setting one
         * client-wide is the caller's responsibility and is better left out.</p>
         *
         * <p>The value is limited to ISO-8859-1 (Latin-1) text, the characters up to U+00FF, without a control character: a character
         * above U+00FF, such as the euro sign, is rejected, while {@code é} is accepted.</p>
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param name  the header name, an HTTP token
         * @param value the header value, ISO-8859-1 text without a control character (a horizontal tab is allowed)
         * @return this builder
         * @throws IllegalArgumentException      when the name is not an HTTP token (a blank name included), the name is
         *                                       {@code Content-Type} or {@code Cookie}, or the value is {@code null}, contains a control
         *                                       character such as a carriage return, a line feed or NUL, or contains a character above
         *                                       U+00FF
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder header(String name, String value) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support header");
        }

        /**
         * Adds a customizer that changes the HTTP request of every call before the session and the customizer of the call do, after the
         * headers of {@link #header(String, String)}. It sees the request attributes {@code graphql.operation.name} and
         * {@code graphql.operation.type}, and it may add a header, for example a token that it reads when the call starts. A customizer
         * that is added more than once runs in the order in which it was added. The client restores the two attributes after the
         * customizers have run.
         *
         * <p>It runs on the thread that makes the call, for every variant of every client and session of this builder, so it must not
         * block.</p>
         *
         * <p>It must not set {@code Content-Type} or {@code Cookie}: the client sets {@code Content-Type} for the body of each call, and
         * the cookie jar of a session replaces {@code Cookie}. Unlike {@link #header(String, String)}, the customizer is not checked.</p>
         *
         * <p>A customizer that throws fails the call before any observer sees it.</p>
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param customizer changes the HTTP request of every call
         * @return this builder
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder requestCustomizer(Consumer<MutableHttpRequest<?>> customizer) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support requestCustomizer");
        }

        /**
         * Adds an observer of the HTTP query and mutation calls of the client (not of subscriptions): it sees the start and the end of
         * each call with its outcome, and the HTTP response when there is one, for a 2xx and for a 4xx or 5xx status alike. It can be
         * called more than once; every observer sees every call, in the order in which they were added. Observers that are beans do not
         * apply to a client from the builder, and an observer that is added here does not apply to an injected client.
         *
         * <p>An observer sees the calls that reach the HTTP exchange. A call on a closed client, and a call whose request customizer
         * throws, fail without a start and without an end.</p>
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param observer the observer
         * @return this builder
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder observer(GraphQLClientObserver observer) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support observer");
        }

        /**
         * Sets the configuration of the HTTP client that the builder creates for the endpoint. The built client owns that transport and
         * closes it on {@link Managed#close()}, so a caller that needs a read timeout, an HTTP version, TLS settings or a redirect
         * policy sets them here and has nothing else to close. The builder uses the configuration as given: it does not change it, and
         * the caller decides every value. The defaults that {@link #build()} describes apply only when no configuration is set. The
         * transport keeps the configuration object by reference, so do not change it after {@link #build()}; two builds from one object
         * share it.
         *
         * <p>Two settings matter to a client that sends GraphQL requests. With {@code followRedirects} on, a redirect makes the
         * transport send the request again, with its headers, to the host that the answer names; with it off, a 3xx status ends the call
         * with a {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException} that carries the status and the headers
         * of the answer. A caller that sends GraphQL requests should switch it off. {@code exceptionOnErrorStatus} does not change what
         * a call returns: the client reads the status, the headers and the body of an error status whether or not the transport throws
         * for it, also for a status that is not in the {@code HttpStatus} enum, such as 520 to 527 or 599, on the Netty and on the JDK
         * transport. The Micronaut keys are {@code follow-redirects} and {@code exception-on-error-status}.</p>
         *
         * <p>One case differs: on the JDK transport with no Netty on the class path, switch {@code exceptionOnErrorStatus} off on the
         * configuration. A transport that throws for an error status decodes a JSON body first, which Micronaut cannot do there, and
         * the call ends with a transport error that has no status. The transport that the builder creates without a configuration has
         * it off.</p>
         *
         * <p>It cannot be combined with {@link #httpClient(HttpClient)}: {@link #build()} then throws an
         * {@link IllegalStateException}. The default implementation throws, because a builder that predates this method cannot honour it
         * silently; the builder of {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param configuration the configuration of the transport that the client owns
         * @return this builder
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder httpClientConfiguration(HttpClientConfiguration configuration) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support httpClientConfiguration");
        }

        /**
         * Sets whether the client sends the W3C trace context of the caller on every call: the {@code traceparent} header, and the
         * {@code tracestate} header when the span has a trace state. The default is {@code false}, so that a call to a host that is not
         * yours carries no trace header unless you ask for it.
         *
         * <p>The context is that of the OpenTelemetry span that is current on the thread that makes the call (that subscribes, for the
         * {@code Publisher} variants), read when the request is built and before it is handed to the transport, so it does not depend on
         * the thread that sends or completes the call. When no valid span is current the call carries no trace header: the client starts
         * no trace of its own and creates no span. The server span of the call is then a child of the span that was current, which the
         * application creates, for example with the OpenTelemetry Java agent or instrumentation of its own.</p>
         *
         * <p>The headers are set after the client-wide {@link #header(String, String) headers} and before the client-wide customizers and the
         * headers of the session, so each of those can replace or remove them, and the customizer of a call has the last word. They never include baggage: see
         * {@link #propagateBaggage(boolean)}. An injected client is not affected by this setting: Micronaut Tracing propagates the context
         * of an injected client with the propagators that its {@code OpenTelemetry} bean is configured with.</p>
         *
         * <p>Setting it to {@code true} requires the OpenTelemetry API ({@code io.opentelemetry:opentelemetry-api}) on the class path of the
         * application, which this library does not bring: {@link #build()} fails with an {@link IllegalStateException} when it is missing.
         * A client built with the setting off does not load any OpenTelemetry class.</p>
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param propagate whether to send the trace context of the current span
         * @return this builder
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder propagateTraceContext(boolean propagate) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support propagateTraceContext");
        }

        /**
         * Sets whether the client sends the OpenTelemetry baggage of the caller on every call, as the W3C {@code baggage} header. The
         * default is {@code false}. It is independent of {@link #propagateTraceContext(boolean)}: baggage is application data (a tenant,
         * a user, a feature flag) that the application put there for its own services, so it is a separate decision from the trace
         * identifiers, and neither setting implies the other.
         *
         * <p>The baggage is that of the current context of the thread that makes the call, with the same timing, ordering and
         * class-path requirement as {@link #propagateTraceContext(boolean)}. A call whose context holds no baggage carries no header.
         * Every entry of the baggage is sent, to the one host of the endpoint, so turn this on only for a server that you trust with
         * all of it.</p>
         *
         * <p>The default implementation throws, because a builder that predates this method cannot honour it silently; the builder of
         * {@link GraphQLHttpClient#builder()} overrides it.</p>
         *
         * @param propagate whether to send the baggage of the current context
         * @return this builder
         * @throws UnsupportedOperationException when the builder does not support the setting
         * @since 2.0.0
         */
        default Builder propagateBaggage(boolean propagate) {
            throw new UnsupportedOperationException(getClass().getName() + " does not support propagateBaggage");
        }

        /**
         * Builds the client. When no HTTP client was supplied, the result owns the client it creates, from the configuration of
         * {@link #httpClientConfiguration(HttpClientConfiguration)} when one was set; when no mapper was supplied, it owns the mapper it
         * creates. {@link Managed#close()} closes both. Without a configuration, the client that the builder creates does not follow
         * redirects ({@code followRedirects} is off): a 3xx status ends a call with a
         * {@link io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException} that carries it instead of replaying the
         * request. Its other settings are those of Micronaut.
         *
         * <p>Without {@link #objectMapper(ObjectMapper)}, this method creates a context for the mapper and blocks until it has started,
         * so do not call it on an event-loop thread.</p>
         *
         * @return a managed client
         * @throws IllegalStateException when the endpoint is missing, when neither a mapper nor a package of generated code is known
         *                               (the message names {@code objectMapper(...)} and {@code modelPackages(...)}), when both a mapper
         *                               and a list of model packages were set, when both an HTTP client and an HTTP client
         *                               configuration were supplied, or when a propagation setting is on and the OpenTelemetry API is
         *                               missing or incompatible
         * @throws IllegalArgumentException when the endpoint is not a valid absolute HTTP(S) URI
         */
        Managed build();
    }

    /**
     * A client built by {@link Builder}. Closing it closes only a transport and a mapper created by the builder; a borrowed transport, one
     * passed to {@link Builder#httpClient(HttpClient)}, and a mapper passed to {@link Builder#objectMapper(ObjectMapper)} stay the
     * caller's: this client never closes them and the caller closes them.
     *
     * <p>After {@link #close()}, every call of this client and of its sessions, whether the client owns its transport or borrows it,
     * fails with an {@link IllegalStateException} and sends no request. A blocking call throws it. A call that returns a
     * {@link java.util.concurrent.CompletableFuture} or a {@link Publisher} returns a failed future or an error publisher, as it does
     * for any other failure before the request is sent. The client guards the call itself because closing the JDK transport of
     * Micronaut does not shut down the {@code java.net.http.HttpClient} below it (on Micronaut 4.10.x and 5.3.x), so a call after the
     * close would otherwise still reach the server.
     */
    interface Managed extends GraphQLHttpClient, AutoCloseable {

        /**
         * Closes this client's internally created transport and mapper, if it has them, and makes every later call of this client and of its
         * sessions fail with an {@link IllegalStateException}. A borrowed transport and a mapper of the caller are not closed. Closing a client that is closed
         * already does nothing.
         */
        @Override
        void close();
    }
}
