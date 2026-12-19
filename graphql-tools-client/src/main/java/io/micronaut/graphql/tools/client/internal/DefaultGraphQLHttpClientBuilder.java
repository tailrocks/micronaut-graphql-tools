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
        HeaderRules.requireName(name, HeaderRules.CLIENT_WIDE);
        HeaderRules.requireValue(name, value);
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
        HttpClient transport = httpClient;
        boolean ownsTransport = transport == null;
        if (ownsTransport) {
            transport = transportFactory.apply(endpointUrl(endpoint),
                    httpClientConfiguration == null ? ownedTransportDefaults() : httpClientConfiguration);
        }
        try {
            return GraphQLHttpClientFactory.createManaged(transport, codec, endpoint.toASCIIString(), cookiePath(endpoint),
                    CookieJar.Limits.DEFAULT, DefaultGraphQLHttpClient.snapshotObservers(observers),
                    ClientWideRequest.of(headers, customizers), sessionHeaders, sessionClock, failOnErrorStatus,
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
