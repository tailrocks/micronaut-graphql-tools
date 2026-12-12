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
import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
import io.micronaut.http.client.ServiceHttpClientConfiguration;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.inject.qualifiers.Qualifiers;
import jakarta.inject.Singleton;

import java.lang.annotation.Annotation;
import java.net.URI;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves the request paths of a {@link GraphQLClient}: the endpoint of the annotation, or {@code /graphql}, under the path of the
 * service URL. Micronaut sends a request whose path starts with a slash to the root of the host, so a service URL such as
 * {@code http://host/shops/foo} loses {@code /shops/foo} unless the client puts it back in front of the endpoint.
 */
@Internal
@Singleton
public final class ServiceEndpoints {

    /** The endpoint of a client that sets neither {@code endpoint} nor {@code webSocketEndpoint}. */
    public static final String DEFAULT_ENDPOINT = "/graphql";

    private final BeanContext beanContext;

    ServiceEndpoints(BeanContext beanContext) {
        this.beanContext = beanContext;
    }

    /**
     * Returns the metadata to look the transport up with: the {@code path} of {@link Client} is hidden, because a client path replaces
     * the path of the service in Micronaut, and the endpoint is sent as a request path under the path of the service instead.
     *
     * @param metadata the annotation metadata of the client
     * @return the metadata for the registry
     */
    public AnnotationMetadata transportMetadata(AnnotationMetadata metadata) {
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
     * Returns the path of the GraphQL endpoint over HTTP: the {@code endpoint} member of {@code @GraphQLClient}, or {@code /graphql},
     * under the path of the service URL.
     *
     * @param metadata the annotation metadata of the client
     * @return the path, which starts with a slash
     */
    public String httpPath(AnnotationMetadata metadata) {
        return join(basePath(metadata), member(metadata, "endpoint").orElse(DEFAULT_ENDPOINT));
    }

    /**
     * Returns the path of the GraphQL endpoint over WebSocket: the {@code webSocketEndpoint} member of {@code @GraphQLClient}, else its
     * {@code endpoint} member, else {@code /graphql}, under the path of the service URL.
     *
     * @param metadata the annotation metadata of the client
     * @return the path, which starts with a slash
     */
    public String webSocketPath(AnnotationMetadata metadata) {
        return join(basePath(metadata), member(metadata, "webSocketEndpoint").or(() -> member(metadata, "endpoint")).orElse(DEFAULT_ENDPOINT));
    }

    /**
     * Joins a base path and an endpoint with exactly one slash between them.
     *
     * @param basePath the path of the service URL, empty or starting with a slash and not ending with one
     * @param endpoint the endpoint, with or without a leading slash
     * @return the path, which starts with a slash
     */
    static String join(String basePath, String endpoint) {
        return basePath + "/" + endpoint.replaceFirst("^/+", "");
    }

    /**
     * Returns the path that the URLs of a service share, without a trailing slash; empty for a URL without a path.
     *
     * @param serviceId the id of the service, for the message
     * @param urls      the URLs of the service
     * @return the path
     * @throws ConfigurationException when the URLs have different paths
     */
    static String basePath(String serviceId, Collection<URI> urls) {
        Set<String> paths = new LinkedHashSet<>();
        for (URI url : urls) {
            String path = url.getRawPath() == null ? "" : url.getRawPath().replaceFirst("/+$", "");
            paths.add(path);
        }
        if (paths.size() > 1) {
            throw new ConfigurationException("The URLs of the service '" + serviceId + "' have different paths " + paths
                    + ", so the endpoint of a GraphQL client cannot be placed under one of them");
        }
        return paths.isEmpty() ? "" : paths.iterator().next();
    }

    private String basePath(AnnotationMetadata metadata) {
        String id = metadata.stringValue(Client.class, "id").filter(value -> !value.isEmpty()).orElse("");
        if (id.startsWith("http://") || id.startsWith("https://")) {
            return basePath(id, Set.of(URI.create(id)));
        }
        return beanContext.findBean(ServiceHttpClientConfiguration.class, Qualifiers.byName(id))
                .map(configuration -> basePath(id, configuration.getUrls()))
                .orElse("");
    }

    private static Optional<String> member(AnnotationMetadata metadata, String name) {
        return metadata.stringValue(GraphQLClient.class, name).filter(value -> !value.isEmpty());
    }
}
