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

import io.micronaut.context.BeanContext;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.AnnotationMetadataDelegate;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.client.ServiceHttpClientConfiguration;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.inject.qualifiers.Qualifiers;
import jakarta.inject.Singleton;

import java.lang.annotation.Annotation;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * Resolves the request paths of a {@link GraphQLClient}. The base path of a service is {@code micronaut.http.services.<id>.path}, as
 * for any Micronaut client, and the endpoint goes under it. The endpoint is not given to Micronaut as the {@code path} of
 * {@link Client}, because that replaces the base path of the service.
 */
@Internal
@Singleton
public final class ServiceEndpoints {

    private static final String DEFAULT_ENDPOINT = "/graphql";

    private final BeanContext beanContext;

    ServiceEndpoints(BeanContext beanContext) {
        this.beanContext = beanContext;
    }

    /**
     * Checks the URL of the service of a client, so that a declarative client fails when its bean is created, not at its first call.
     *
     * @param metadata the annotation metadata of the client
     * @throws ConfigurationException when a URL of the service has a path, which Micronaut drops
     */
    public void requireServiceUrls(AnnotationMetadata metadata) {
        requireServiceUrls(id(metadata));
    }

    /**
     * Checks the URL of a service as {@link #requireServiceUrls(AnnotationMetadata)} does, for a client that has no annotation.
     *
     * @param serviceIdOrUrl the service id or the URL of the server
     * @throws ConfigurationException when a URL of the service has a path, which Micronaut drops
     */
    public void requireServiceUrls(String serviceIdOrUrl) {
        service(serviceIdOrUrl).ifPresent(ServiceEndpoints::requireNoUrlPath);
    }

    /**
     * Returns the metadata to look the transport up with: the {@code path} of {@link Client} is hidden, so the registry keeps the base
     * path of the service, and the endpoint is sent as the path of each request.
     *
     * @param metadata the annotation metadata of the client
     * @return the metadata for the registry
     * @throws ConfigurationException when a URL of the service has a path, which Micronaut drops
     */
    public AnnotationMetadata transportMetadata(AnnotationMetadata metadata) {
        requireServiceUrls(metadata);
        return new AnnotationMetadataDelegate() {
            @Override
            public AnnotationMetadata getAnnotationMetadata() {
                return metadata;
            }

            @Override
            public Optional<String> stringValue(Class<? extends Annotation> annotation, String member) {
                if (annotation == Client.class && "path".equals(member)) {
                    return Optional.empty();
                }
                return metadata.stringValue(annotation, member);
            }
        };
    }

    /**
     * Returns the path of the request over HTTP: the {@code endpoint} member of {@code @GraphQLClient}, or {@code /graphql}. The
     * transport puts the base path of the service in front of it.
     *
     * @param metadata the annotation metadata of the client
     * @return the path, which starts with a slash
     */
    public String httpPath(AnnotationMetadata metadata) {
        return httpPath(member(metadata, "endpoint").orElse(null));
    }

    /**
     * Returns the path of the request over HTTP for an endpoint that has no annotation: the endpoint, or {@code /graphql} for none.
     *
     * @param endpoint the endpoint, with or without a leading slash, or {@code null} for the default
     * @return the path, which starts with a slash
     */
    public static String httpPath(@Nullable String endpoint) {
        return join("", endpoint == null || endpoint.isEmpty() ? DEFAULT_ENDPOINT : endpoint);
    }

    /**
     * Returns the path of the handshake over WebSocket: the {@code webSocketEndpoint} member of {@code @GraphQLClient}, else its
     * {@code endpoint} member, else {@code /graphql}. The transport puts the base path of the service in front of it.
     *
     * @param metadata the annotation metadata of the client
     * @return the path, which starts with a slash
     */
    public String webSocketPath(AnnotationMetadata metadata) {
        return join("", member(metadata, "webSocketEndpoint").or(() -> member(metadata, "endpoint")).orElse(DEFAULT_ENDPOINT));
    }

    /**
     * Returns the path of the endpoint on the server, which the cookies of a session are matched against: the base path of the
     * service and {@link #httpPath(AnnotationMetadata)}, without its query string and fragment.
     *
     * @param metadata the annotation metadata of the client
     * @return the path, which starts with a slash
     */
    public String serverPath(AnnotationMetadata metadata) {
        return serverPath(id(metadata), member(metadata, "endpoint").orElse(null));
    }

    /**
     * Returns the path of the handshake on the server, which the cookies of a session are matched against when it opens a WebSocket:
     * the base path of the service and {@link #webSocketPath(AnnotationMetadata)}, without its query string and fragment.
     *
     * @param metadata the annotation metadata of the client
     * @return the path, which starts with a slash
     */
    public String serverWebSocketPath(AnnotationMetadata metadata) {
        return withoutQuery(join(basePath(id(metadata)), webSocketPath(metadata)));
    }

    /**
     * Returns the path of the endpoint on the server for a client that has no annotation, as {@link #serverPath(AnnotationMetadata)}
     * does.
     *
     * @param serviceIdOrUrl the service id or the URL of the server
     * @param endpoint       the endpoint, or {@code null} for the default
     * @return the path, which starts with a slash
     */
    public String serverPath(String serviceIdOrUrl, @Nullable String endpoint) {
        return withoutQuery(join(basePath(serviceIdOrUrl), endpoint == null || endpoint.isEmpty() ? DEFAULT_ENDPOINT : endpoint));
    }

    private String basePath(String id) {
        return service(id).map(configuration -> configuration.getPath().orElse("")).orElseGet(() -> urlPath(id));
    }

    private static String urlPath(String id) {
        if (!id.startsWith("http://") && !id.startsWith("https://")) {
            return "";
        }
        String path = URI.create(id).getRawPath();
        return path == null ? "" : path;
    }

    private static String id(AnnotationMetadata metadata) {
        return metadata.stringValue(Client.class, "id").filter(value -> !value.isEmpty()).orElse("");
    }

    /**
     * Cuts the query string and the fragment off a path: they are part of the address of a request, and no part of the path that a
     * cookie is matched against.
     */
    private static String withoutQuery(String path) {
        return path.split("[?#]", 2)[0];
    }

    /**
     * Joins a base path and an endpoint with exactly one slash between them.
     *
     * @param basePath the base path of the service, with or without slashes at its ends, or empty
     * @param endpoint the endpoint, with or without a leading slash
     * @return the path, which starts with a slash
     */
    static String join(String basePath, String endpoint) {
        String base = basePath.replaceAll("^/+|/+$", "");
        String path = endpoint.replaceFirst("^/+", "");
        return base.isEmpty() ? "/" + path : "/" + base + "/" + path;
    }

    private Optional<ServiceHttpClientConfiguration> service(String id) {
        return beanContext.findBean(ServiceHttpClientConfiguration.class, Qualifiers.byName(id));
    }

    private static void requireNoUrlPath(ServiceHttpClientConfiguration configuration) {
        for (URI url : configuration.getUrls()) {
            String rawPath = url.getRawPath();
            if (rawPath != null && !rawPath.isEmpty() && !"/".equals(rawPath)) {
                // the raw path tells that there is a path; the message shows the decoded one, as the configuration reads it
                String path = url.getPath();
                String id = configuration.getServiceId();
                throw new ConfigurationException("The URL of the service '" + id + "' has the path " + path + ": move " + path
                        + " to micronaut.http.services." + id + ".path");
            }
        }
    }

    /**
     * Returns the {@code read-idle-timeout} of the configuration that the registry gives the transport of a client: the class of
     * {@code @GraphQLClient(configuration)}, else the configuration named after the service id, else the default one.
     *
     * @param metadata the annotation metadata of the client
     * @return the timeout, or {@code null} when the configuration has none
     */
    public @Nullable Duration readIdleTimeout(AnnotationMetadata metadata) {
        HttpClientConfiguration configuration = metadata.classValue(Client.class, "configuration")
                .<HttpClientConfiguration>map(type -> (HttpClientConfiguration) beanContext.getBean(type))
                .or(() -> beanContext.findBean(HttpClientConfiguration.class, Qualifiers.byName(id(metadata))))
                .orElseGet(() -> beanContext.getBean(HttpClientConfiguration.class));
        return configuration.getReadIdleTimeout().orElse(null);
    }

    /**
     * Tells whether the client fails a call on an error status: the {@code failOnErrorStatus} member of {@code @GraphQLClient}.
     *
     * @param metadata the annotation metadata of the client
     * @return {@code true} when a 4xx or 5xx response with a GraphQL body is a transport failure
     */
    public boolean failOnErrorStatus(AnnotationMetadata metadata) {
        return metadata.booleanValue(GraphQLClient.class, "failOnErrorStatus").orElse(false);
    }

    private static Optional<String> member(AnnotationMetadata metadata, String name) {
        return metadata.stringValue(GraphQLClient.class, name).filter(value -> !value.isEmpty());
    }
}
