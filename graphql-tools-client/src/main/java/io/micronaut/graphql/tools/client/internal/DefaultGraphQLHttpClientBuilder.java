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
import io.micronaut.http.client.DefaultHttpClientConfiguration;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.serde.ObjectMapper;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;

/**
 * Builds a client that shares the request and response implementation with injected clients.
 */
@Internal
public final class DefaultGraphQLHttpClientBuilder implements GraphQLHttpClient.Builder {

    private URI endpoint;
    private ObjectMapper objectMapper;
    private HttpClient httpClient;
    private Map<String, String> sessionHeaders = Map.of();
    private Clock sessionClock = Clock.systemUTC();
    private boolean failOnErrorStatus;

    /**
     * Creates the builder.
     */
    public DefaultGraphQLHttpClientBuilder() {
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
    public GraphQLHttpClient.Managed build() {
        URI endpoint = requireEndpoint(this.endpoint);
        ObjectMapper objectMapper = this.objectMapper;
        if (objectMapper == null) {
            throw new IllegalStateException("The objectMapper setting is required to build a GraphQLHttpClient");
        }

        GraphQLCodec codec = GraphQLCodec.create(objectMapper);
        HttpClient transport = httpClient;
        boolean ownsTransport = transport == null;
        if (ownsTransport) {
            transport = HttpClient.create(endpointUrl(endpoint), ownedTransportDefaults());
        }
        try {
            return GraphQLHttpClientFactory.createManaged(transport, codec, endpoint.toASCIIString(), cookiePath(endpoint),
                    CookieJar.Limits.DEFAULT, sessionHeaders, sessionClock, failOnErrorStatus, ownsTransport ? transport : null);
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
     * The configuration of the transport that the builder creates: the defaults of Micronaut, with one change. The transport hands an
     * error status over as a response, because the client reads the status itself. A transport that throws for it first decodes a JSON
     * body to the error type of Micronaut, and the JDK transport cannot do that on a class path without Netty (the JSON parser of
     * Micronaut names a Netty class): for a body that is not a JSON object the call then never ended.
     *
     * @return the configuration of the owned transport
     */
    private static HttpClientConfiguration ownedTransportDefaults() {
        DefaultHttpClientConfiguration configuration = new DefaultHttpClientConfiguration();
        configuration.setExceptionOnErrorStatus(false);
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
