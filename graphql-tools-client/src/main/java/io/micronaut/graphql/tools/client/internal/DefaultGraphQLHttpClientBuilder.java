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
import org.jspecify.annotations.Nullable;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Builds a client that shares the request and response implementation with injected clients.
 */
@Internal
public final class DefaultGraphQLHttpClientBuilder implements GraphQLHttpClient.Builder {

    /** The package of the client's own types, which every mapper that the builder creates can decode. */
    private static final String CLIENT_PACKAGE = "io.micronaut.graphql.tools.client";

    private final @Nullable ClassLoader stampLoader;
    private final Function<List<String>, ObjectMapper.CloseableObjectMapper> mappers;
    private final BiFunction<URL, HttpClientConfiguration, HttpClient> transportFactory;
    private URI endpoint;
    private ObjectMapper objectMapper;
    private List<String> modelPackages;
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
     * Creates the builder. A client without a mapper reads the stamps through the context class loader of the thread that calls
     * {@link #build()}.
     */
    public DefaultGraphQLHttpClientBuilder() {
        this(null, DefaultGraphQLHttpClientBuilder::createMapper, HttpClient::create);
    }

    /**
     * Creates a builder whose owned transport comes from the factory, so that a test can choose the transport implementation.
     *
     * @param transportFactory creates the transport for the endpoint URL from a configuration
     */
    DefaultGraphQLHttpClientBuilder(BiFunction<URL, HttpClientConfiguration, HttpClient> transportFactory) {
        this(null, DefaultGraphQLHttpClientBuilder::createMapper, transportFactory);
    }

    DefaultGraphQLHttpClientBuilder(@Nullable ClassLoader stampLoader) {
        this(stampLoader, DefaultGraphQLHttpClientBuilder::createMapper);
    }

    DefaultGraphQLHttpClientBuilder(@Nullable ClassLoader stampLoader, Function<List<String>, ObjectMapper.CloseableObjectMapper> mappers) {
        this(stampLoader, mappers, HttpClient::create);
    }

    DefaultGraphQLHttpClientBuilder(@Nullable ClassLoader stampLoader, Function<List<String>, ObjectMapper.CloseableObjectMapper> mappers,
                                    BiFunction<URL, HttpClientConfiguration, HttpClient> transportFactory) {
        this.stampLoader = stampLoader;
        this.mappers = mappers;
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
    public GraphQLHttpClient.Builder modelPackages(String... packages) {
        Objects.requireNonNull(packages, "packages must not be null");
        if (packages.length == 0) {
            throw new IllegalArgumentException("modelPackages needs at least one package");
        }
        List<String> checked = new ArrayList<>(packages.length);
        for (String name : packages) {
            checked.add(GeneratedPackages.requireName(Objects.requireNonNull(name, "a package must not be null")));
        }
        this.modelPackages = List.copyOf(checked);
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
        if (objectMapper != null && modelPackages != null) {
            throw new IllegalStateException("modelPackages(...) limits the mapper that the client creates, and objectMapper(...) gives it one:"
                    + " set one of them");
        }
        if (httpClient != null && httpClientConfiguration != null) {
            throw new IllegalStateException("Set either httpClient or httpClientConfiguration to build a GraphQLHttpClient, not both: "
                    + "a borrowed transport is configured by its owner, and the configuration is for a transport that the client creates");
        }
        // before the mapper and the transport: a refusal (a setting is on without a usable OpenTelemetry API) leaves nothing to close
        Consumer<MutableHttpRequest<?>> propagation = TracePropagation.create(propagateTraceContext, propagateBaggage);
        ObjectMapper.CloseableObjectMapper owned = objectMapper == null ? createOwnedMapper() : null;
        HttpClient transport = null;
        try {
            GraphQLCodec codec = GraphQLCodec.create(owned != null ? owned : objectMapper);
            boolean ownsTransport = httpClient == null;
            transport = ownsTransport
                    ? transportFactory.apply(endpointUrl(endpoint), httpClientConfiguration == null ? ownedTransportDefaults() : httpClientConfiguration)
                    : httpClient;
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
                    ownsTransport ? transport : null, owned);
        } catch (RuntimeException | Error failure) {
            if (transport != null && transport != httpClient) {
                closeAfter(failure, transport);
            }
            if (owned != null) {
                closeAfter(failure, owned);
            }
            throw failure;
        }
    }

    private ObjectMapper.CloseableObjectMapper createOwnedMapper() {
        Set<String> packages = new LinkedHashSet<>();
        packages.add(CLIENT_PACKAGE);
        if (modelPackages != null) {
            packages.addAll(modelPackages);
        } else {
            ClassLoader loader = stampLoader != null ? stampLoader : contextClassLoader();
            List<String> stamped = GeneratedPackages.read(loader);
            if (stamped.isEmpty()) {
                throw new IllegalStateException("No class path stamp (" + GeneratorVersionGuard.STAMP + ") names the packages of generated code,"
                        + " so the client has no mapper that knows your models. Give the client a mapper with objectMapper(...), or list the"
                        + " packages of the generated models with modelPackages(...)");
            }
            packages.addAll(stamped);
        }
        return mappers.apply(List.copyOf(packages));
    }

    private static ClassLoader contextClassLoader() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context != null ? context : DefaultGraphQLHttpClientBuilder.class.getClassLoader();
    }

    private static ObjectMapper.CloseableObjectMapper createMapper(List<String> packages) {
        return ObjectMapper.create(Map.of(), packages.toArray(String[]::new));
    }

    private static void closeAfter(Throwable failure, AutoCloseable resource) {
        try {
            resource.close();
        } catch (Exception | Error closeFailure) {
            failure.addSuppressed(closeFailure);
        }
    }

    /**
     * The configuration of a transport that the builder creates when the caller gives none. A redirect is an answer of the server, not a
     * second request: following it would send the request again, with its headers and cookies, to the host that the answer names. The
     * transport hands an error status over as a response, because the client reads the status itself: a transport that throws for it
     * first decodes a JSON body to the error type of Micronaut, and the JDK transport cannot do that on a class path without Netty
     * (the JSON parser of Micronaut names a Netty class), so the call ended with a {@code NoClassDefFoundError} instead of the answer.
     *
     * @return the configuration of the owned transport
     */
    private static HttpClientConfiguration ownedTransportDefaults() {
        DefaultHttpClientConfiguration configuration = new DefaultHttpClientConfiguration();
        configuration.setFollowRedirects(false);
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
