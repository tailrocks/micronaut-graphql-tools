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
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.GraphQLHttpClient;
import io.micronaut.graphql.tools.client.internal.observer.ClientRequestObserver;
import io.micronaut.graphql.tools.client.registry.GraphQLHttpClients;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;

import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The registry of clients, one for each {@link ClientKey}. A client is created on the first call that asks for its key, by the same
 * {@link ClientAssembler} as the client of an injection point, so the registry costs nothing at startup. A lock serializes the creation
 * and the close, so that a key is created once, and a client is never created after the close; a lookup of a client that exists takes no
 * lock, and the observers of the application are fetched before the lock is taken, so that no bean creation runs inside it. A lock, not
 * {@code synchronized}, because creating a client can block on the HTTP client.
 */
@Internal
@Singleton
final class DefaultGraphQLHttpClients implements GraphQLHttpClients {

    static final String CLOSED = "The GraphQLHttpClients registry is closed with its application context: no client is created";
    static final String CLOSED_CALL = "The client of the GraphQLHttpClients registry is closed with its application context; a call after that is not sent";

    private final ClientAssembler assembler;
    private final BeanContext beanContext;
    private final ConcurrentHashMap<ClientKey, GraphQLHttpClient> clients = new ConcurrentHashMap<>();
    private final ReentrantLock lock = new ReentrantLock();
    private volatile boolean closed;

    DefaultGraphQLHttpClients(ClientAssembler assembler, BeanContext beanContext) {
        this.assembler = assembler;
        this.beanContext = beanContext;
    }

    @Override
    public GraphQLHttpClient forService(String serviceIdOrUrl) {
        return client(ClientKey.of(serviceIdOrUrl, null, false));
    }

    @Override
    public GraphQLHttpClient forService(String serviceIdOrUrl, String endpoint) {
        return client(ClientKey.of(serviceIdOrUrl, Objects.requireNonNull(endpoint, "endpoint"), false));
    }

    /**
     * Returns the client of a key, which a configured client shares with a call of the registry for the same key.
     *
     * @param key the key
     * @return the client, the same instance for a key
     * @throws IllegalStateException when the registry is closed
     */
    GraphQLHttpClient client(ClientKey key) {
        requireOpen();
        GraphQLHttpClient client = clients.get(key);
        if (client != null) {
            return client;
        }
        // fetched before the lock, because creating an observer bean can run any code and must not run while the lock is held; when another
        // thread creates the client first, this list is dropped
        Collection<ClientRequestObserver> observers = beanContext.getBeansOfType(ClientRequestObserver.class);
        lock.lock();
        try {
            requireOpen();
            client = clients.get(key);
            if (client == null) {
                client = assembler.forKey(key, observers, () -> closed);
                clients.put(key, client);
            }
            return client;
        } finally {
            lock.unlock();
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException(CLOSED);
        }
    }

    @PreDestroy
    void close() {
        lock.lock();
        try {
            closed = true;
            clients.clear();
        } finally {
            lock.unlock();
        }
    }
}
