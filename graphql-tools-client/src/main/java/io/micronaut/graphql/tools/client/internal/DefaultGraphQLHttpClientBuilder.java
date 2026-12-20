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
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.serde.ObjectMapper;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Builds a client that shares the request and response implementation with injected clients.
 */
@Internal
public final class DefaultGraphQLHttpClientBuilder implements GraphQLHttpClient.Builder {

    private final BiFunction<URL, HttpClientConfiguration, HttpClient> transportFactory;
    private URI endpoint;
    private ObjectMapper objectMapper;
    private HttpClient httpClient;
    private HttpClientConfiguration httpClientConfiguration;
    private Map<String, String> sessionHeaders = Map.of();
    private Clock sessionClock = Clock.systemUTC();
    private boolean failOnErrorStatus;
    private boolean propagateTraceContext;
    private boolean propagateBaggage;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private final List<Consumer<MutableHttpRequest<?>>> customizers = new ArrayList<>();
    private final List<GraphQLClientObserver> observers = new ArrayList<>();

    /**
     * Creates the builder.
     */
    public DefaultGraphQLHttpClientBuilder() {
        this(HttpClient::create);
    }

    /**
     * Creates a builder whose owned transport comes from the factory, so that a test can choose the transport implementation.
     *
     * @param transportFactory creates the transport for the endpoint URL from a configuration
     */
    DefaultGraphQLHttpClientBuilder(BiFunction<URL, HttpClientConfiguration, HttpClient> transportFactory) {
        this.transportFactory = transportFactory;
    }

    @Override
    public GraphQLHttpClient.Builder endpoint(URI endpoint) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint must not be null");
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder objectMapper(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder httpClient(HttpClient httpClient) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient must not be null");
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder httpClientConfiguration(HttpClientConfiguration configuration) {
        this.httpClientConfiguration = Objects.requireNonNull(configuration, "httpClientConfiguration must not be null");
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder sessionHeaders(Map<String, String> headers) {
        this.sessionHeaders = DefaultGraphQLHttpClient.immutableHeaders(headers);
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder sessionClock(Clock clock) {
        this.sessionClock = Objects.requireNonNull(clock, "sessionClock must not be null");
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder failOnErrorStatus(boolean failOnErrorStatus) {
        this.failOnErrorStatus = failOnErrorStatus;
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder header(String name, String value) {
        if (name == null || !isToken(name)) {
            throw new IllegalArgumentException("A header name must be a non-empty HTTP token");
        }
        if (name.equalsIgnoreCase("Content-Type")) {
            throw new IllegalArgumentException("The header Content-Type cannot be set client-wide: the client sets the content type of each call");
        }
        if (name.equalsIgnoreCase("Cookie")) {
            throw new IllegalArgumentException("The header Cookie cannot be set client-wide: the cookie jar of a session owns the cookies");
        }
        if (value == null) {
            throw new IllegalArgumentException("The value of the header " + name + " must not be null");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < ' ' && c != '\t' || c >= 0x7f && c <= 0x9f) {
                throw new IllegalArgumentException("The value of the header " + name + " must not contain a control character (found U+"
                        + String.format("%04X", (int) c) + " at index " + i + ")");
            }
            if (c > 0xff) {
                int codePoint = value.codePointAt(i);
                throw new IllegalArgumentException("The value of the header " + name + " must be ISO-8859-1 text, but it contains U+"
                        + String.format("%04X", codePoint) + " at index " + i);
            }
        }
        headers.keySet().removeIf(existing -> existing.equalsIgnoreCase(name));
        headers.put(name, value);
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder requestCustomizer(Consumer<MutableHttpRequest<?>> customizer) {
        customizers.add(Objects.requireNonNull(customizer, "customizer must not be null"));
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder observer(GraphQLClientObserver observer) {
        observers.add(Objects.requireNonNull(observer, "observer must not be null"));
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder propagateTraceContext(boolean propagate) {
        this.propagateTraceContext = propagate;
        return this;
    }

    @Override
    public GraphQLHttpClient.Builder propagateBaggage(boolean propagate) {
        this.propagateBaggage = propagate;
        return this;
    }

    @Override
    public GraphQLHttpClient.Managed build() {
        URI endpoint = requireEndpoint(this.endpoint);
        ObjectMapper objectMapper = this.objectMapper;
        if (objectMapper == null) {
            throw new IllegalStateException("The objectMapper setting is required to build a GraphQLHttpClient");
        }

        if (httpClient != null && httpClientConfiguration != null) {
            throw new IllegalStateException("Set either httpClient or httpClientConfiguration to build a GraphQLHttpClient, not both: "
                    + "a borrowed transport is configured by its owner, and the configuration is for a transport that the client creates");
        }

        GraphQLCodec codec = GraphQLCodec.create(objectMapper);
        // before the transport: a refusal (a setting is on without a usable OpenTelemetry API) leaves nothing to close
        Consumer<MutableHttpRequest<?>> propagation = TracePropagation.create(propagateTraceContext, propagateBaggage);
        HttpClient transport = httpClient;
        boolean ownsTransport = transport == null;
        if (ownsTransport) {
            transport = transportFactory.apply(endpointUrl(endpoint),
                    httpClientConfiguration == null ? ownedTransportDefaults() : httpClientConfiguration);
        }
        try {
            List<Consumer<MutableHttpRequest<?>>> clientWide = customizers;
            if (propagation != null) {
                // the first client-wide customizer: the later customizers, the session and the call can replace what it sets
                clientWide = new ArrayList<>(customizers.size() + 1);
                clientWide.add(propagation);
                clientWide.addAll(customizers);
            }
            return GraphQLHttpClientFactory.createManaged(transport, codec, endpoint.toASCIIString(), cookiePath(endpoint),
                    CookieJar.Limits.DEFAULT, DefaultGraphQLHttpClient.snapshotObservers(observers),
                    ClientWideRequest.of(headers, clientWide), sessionHeaders, sessionClock, failOnErrorStatus,
                    ownsTransport ? transport : null);
        } catch (RuntimeException | Error failure) {
            if (ownsTransport) {
                try {
                    transport.close();
                } catch (RuntimeException | Error closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw failure;
        }
    }

    private static boolean isToken(String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean token = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || "!#$%&'*+-.^_`|~".indexOf(c) >= 0;
            if (!token) {
                return false;
            }
        }
        return true;
    }

    /**
     * The configuration of a transport that the builder creates when the caller gives none. A redirect is an answer of the server, not a
     * second request: following it would send the request again, with its headers and cookies, to the host that the answer names.
     *
     * @return the configuration of the owned transport
     */
    private static HttpClientConfiguration ownedTransportDefaults() {
        DefaultHttpClientConfiguration configuration = new DefaultHttpClientConfiguration();
        configuration.setFollowRedirects(false);
        return configuration;
    }

    private static URI requireEndpoint(URI endpoint) {
        if (endpoint == null) {
            throw new IllegalStateException("The endpoint setting is required to build a GraphQLHttpClient");
        }
        String scheme = endpoint.getScheme();
        boolean http = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!endpoint.isAbsolute() || !http || endpoint.getHost() == null || endpoint.getHost().isBlank()
                || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null) {
            throw new IllegalArgumentException("The endpoint setting must be an absolute HTTP(S) URI with a host and no query or fragment");
        }
        return endpoint;
    }

    private static String cookiePath(URI endpoint) {
        String path = endpoint.getRawPath();
        return path == null || path.isEmpty() ? "/" : path;
    }

    private static URL endpointUrl(URI endpoint) {
        try {
            return endpoint.toURL();
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("The endpoint setting must be a valid HTTP(S) URI", e);
        }
    }
}
