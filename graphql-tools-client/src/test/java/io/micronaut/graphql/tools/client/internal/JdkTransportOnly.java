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
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.client.HttpClientRegistry;
import io.micronaut.http.client.HttpVersionSelection;
import io.micronaut.http.client.LoadBalancer;
import io.micronaut.http.client.jdk.DefaultJdkHttpClientRegistry;
import io.micronaut.http.client.netty.DefaultNettyHttpClientRegistry;
import io.micronaut.inject.InjectionPoint;
import jakarta.inject.Singleton;

/**
 * Takes the place of the Netty client registry in a context that sets {@code test.jdk-transport} and hands out the clients of the
 * registry of the JDK HTTP client, so that every client the context injects runs on the JDK transport. The test classpath carries both
 * HTTP clients, and the Netty registry wins without this.
 */
@Singleton
@Requires(property = "test.jdk-transport", value = "true")
@Replaces(DefaultNettyHttpClientRegistry.class)
final class JdkTransportOnly implements HttpClientRegistry<HttpClient> {

    private final DefaultJdkHttpClientRegistry jdk;

    JdkTransportOnly(DefaultJdkHttpClientRegistry jdk) {
        this.jdk = jdk;
    }

    @Override
    public HttpClient getClient(AnnotationMetadata metadata) {
        return jdk.getClient(metadata);
    }

    @Override
    public HttpClient getClient(HttpVersionSelection version, String clientId, String path) {
        return jdk.getClient(version, clientId, path);
    }

    @Override
    public HttpClient resolveClient(InjectionPoint<?> injectionPoint, LoadBalancer loadBalancer, HttpClientConfiguration configuration,
                                    BeanContext beanContext) {
        return jdk.resolveClient(injectionPoint, loadBalancer, configuration, beanContext);
    }

    @Override
    public void disposeClient(AnnotationMetadata metadata) {
        jdk.disposeClient(metadata);
    }
}
