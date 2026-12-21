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
package io.micronaut.graphql.tools.client.registry;

import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.HttpClientConfiguration;
import io.micronaut.http.client.HttpClientRegistry;
import io.micronaut.http.client.HttpVersionSelection;
import io.micronaut.http.client.LoadBalancer;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.http.client.jdk.DefaultJdkHttpClientRegistry;
import io.micronaut.http.client.netty.DefaultNettyHttpClientRegistry;
import io.micronaut.inject.InjectionPoint;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Takes the place of the Netty client registry, hands out the clients of the JDK registry and records each lookup, so that a spec can
 * count how many times the library asked for a transport, and for which service.
 */
@Singleton
@Requires(property = "registry.counting", value = "true")
@Replaces(DefaultNettyHttpClientRegistry.class)
public final class CountingTransport implements HttpClientRegistry<HttpClient> {

    private final DefaultJdkHttpClientRegistry jdk;
    private final List<String> lookups = new CopyOnWriteArrayList<>();
    private final AtomicReference<Gate> gate = new AtomicReference<>();

    CountingTransport(DefaultJdkHttpClientRegistry jdk) {
        this.jdk = jdk;
    }

    /**
     * Parks the next lookup of a transport by service id, which the registry makes while it holds its lock: the lookup counts down
     * {@code entered}, then waits until {@code release} is counted down, for 30 seconds at most.
     *
     * @param entered counted down when the lookup arrives
     * @param release the lookup continues when this reaches zero
     */
    public void holdNextLookup(CountDownLatch entered, CountDownLatch release) {
        gate.set(new Gate(entered, release));
    }

    /**
     * @return the service ids that were looked up, in order
     */
    public List<String> lookups() {
        return List.copyOf(lookups);
    }

    @Override
    public HttpClient getClient(AnnotationMetadata metadata) {
        lookups.add(metadata.stringValue(Client.class).orElse(""));
        return jdk.getClient(metadata);
    }

    @Override
    public HttpClient getClient(HttpVersionSelection version, String clientId, String path) {
        lookups.add(clientId);
        Gate held = gate.getAndSet(null);
        if (held != null) {
            held.pass();
        }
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

    private record Gate(CountDownLatch entered, CountDownLatch release) {
        void pass() {
            entered.countDown();
            try {
                if (!release.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("The held lookup was not released");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
