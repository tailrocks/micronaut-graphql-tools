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
package io.micronaut.graphql.tools.internal.ws;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.http.HttpRequest;
import reactor.core.Disposable;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Everything the handler keeps for one WebSocket connection, in the attributes of its {@code WebSocketSession}: whether
 * {@code connection_init} arrived and was accepted, the attributes the interceptors returned, and the running operations by
 * id. One object per connection and no field of it is read by a resolver, so a field costs nothing. {@link #close()}
 * disposes every operation, cancels the timers and releases the rest, so nothing outlives the connection, and an operation is found only
 * through the session of the client that started it.
 */
@Internal
final class WsSessionState {

    static final String KEY = "graphql-tools.ws-session-state";

    /** The value of {@link #unansweredSince} when every ping was answered. */
    private static final long NONE = Long.MIN_VALUE;

    /** The value of {@link #unansweredSince} once the connection was judged dead: a late message cannot revive it. */
    private static final long EXPIRED = Long.MIN_VALUE + 1;

    private final HttpRequest<?> upgradeRequest;
    private final AtomicBoolean initReceived = new AtomicBoolean();
    private final ConcurrentHashMap<String, Disposable> operations = new ConcurrentHashMap<>();
    private volatile boolean acknowledged;
    private volatile boolean closed;
    private volatile boolean keepAlive;
    private volatile Map<String, Object> attributes = Collections.emptyMap();
    @Nullable
    private volatile Future<?> initTimeout;
    @Nullable
    private volatile Future<?> keepAliveTimer;
    private final AtomicLong unansweredSince = new AtomicLong(NONE);

    WsSessionState(HttpRequest<?> upgradeRequest) {
        this.upgradeRequest = upgradeRequest;
    }

    HttpRequest<?> upgradeRequest() {
        return upgradeRequest;
    }

    /** @return true for the first {@code connection_init} of the connection, false for every later one */
    boolean firstInit() {
        return initReceived.compareAndSet(false, true);
    }

    void initTimeout(Future<?> timeout) {
        initTimeout = timeout;
        if (closed) {
            timeout.cancel(false);
        }
    }

    void cancelInitTimeout() {
        Future<?> timeout = initTimeout;
        if (timeout != null) {
            timeout.cancel(false);
        }
    }

    /**
     * Keeps the one repeating timer of the keep-alive. A timer that arrives after the connection closed is cancelled at
     * once, so that none outlives the connection.
     *
     * @param timer the repeating task that sends the pings
     */
    void keepAliveTimer(Future<?> timer) {
        keepAliveTimer = timer;
        if (closed) {
            timer.cancel(false);
        }
    }

    void cancelKeepAlive() {
        Future<?> timer = keepAliveTimer;
        if (timer != null) {
            timer.cancel(false);
        }
    }

    /** Records that the client sent a message: it is alive, so no ping is unanswered. A connection judged dead stays so. */
    void heard() {
        unansweredSince.updateAndGet(since -> since == EXPIRED ? EXPIRED : NONE);
    }

    /**
     * The step of a keep-alive tick that decides, before the ping is written, whether the client is dead. When no ping is
     * unanswered, the ping that the tick is about to send is recorded, so that a message that answers it cannot be
     * overwritten by the record. When one is, the connection is dead if the oldest is at least {@code timeoutNanos} old,
     * and only if no message of the client cleared it meanwhile. Only the keep-alive task calls it, one run at a time.
     *
     * @param now          {@code System.nanoTime()} of the tick
     * @param timeoutNanos how old an unanswered ping may get
     * @return true when the connection is dead and the tick must close it instead of pinging
     */
    boolean pingOrExpired(long now, long timeoutNanos) {
        while (true) {
            long since = unansweredSince.get();
            if (since == EXPIRED) {
                return true;
            }
            if (since == NONE) {
                if (unansweredSince.compareAndSet(NONE, now)) {
                    return false;
                }
            } else if (now - since < timeoutNanos) {
                return false;
            } else if (unansweredSince.compareAndSet(since, EXPIRED)) {
                return true;
            }
        }
    }

    void acknowledge(Map<String, Object> connectionAttributes) {
        attributes = connectionAttributes;
        acknowledged = true;
    }

    boolean acknowledged() {
        return acknowledged;
    }

    Map<String, Object> attributes() {
        return attributes;
    }

    /** How {@link #register} answered. */
    enum Registration {

        /** The operation is registered. */
        REGISTERED,

        /** An operation with this id already runs on the connection. */
        DUPLICATE,

        /** The connection runs as many operations as it may, and this id is not one of them. */
        LIMIT

    }

    /**
     * Messages of one connection arrive one after the other and an operation only ever leaves the map meanwhile, so the
     * count that the limit is checked against can only be too high, never too low.
     *
     * @param id            the operation id
     * @param handle        cancels the operation
     * @param maxOperations the most operations the connection may run at once, {@code 0} for no limit
     * @return {@link Registration#DUPLICATE} when an operation with this id already runs on this connection, which wins
     * over {@link Registration#LIMIT}; when the connection is closed, the handle is disposed
     */
    Registration register(String id, Disposable handle, int maxOperations) {
        if (maxOperations > 0 && operations.size() >= maxOperations && !operations.containsKey(id)) {
            return Registration.LIMIT;
        }
        if (operations.putIfAbsent(id, handle) != null) {
            return Registration.DUPLICATE;
        }
        if (closed) {
            operations.remove(id, handle);
            handle.dispose();
        }
        return Registration.REGISTERED;
    }

    /**
     * Removes the operation when it finished by itself.
     *
     * @param id     the operation id
     * @param handle the handle that was registered
     */
    void finished(String id, Disposable handle) {
        operations.remove(id, handle);
    }

    /**
     * Cancels the operation of this connection with that id, if there is one.
     *
     * @param id the operation id
     * @return whether there was one
     */
    boolean cancel(String id) {
        Disposable handle = operations.remove(id);
        if (handle != null) {
            handle.dispose();
            return true;
        }
        return false;
    }

    /** @return whether the connection receives the keep-alive messages of the Apollo protocol */
    boolean keepAlive() {
        return keepAlive;
    }

    void keepAlive(boolean enabled) {
        keepAlive = enabled;
    }

    /** Ends the session of the Apollo protocol without closing the socket: the operations are cancelled and the keep-alive stops. */
    void terminate() {
        keepAlive = false;
        for (String id : operations.keySet()) {
            cancel(id);
        }
    }

    boolean closed() {
        return closed;
    }

    void close() {
        closed = true;
        cancelInitTimeout();
        cancelKeepAlive();
        for (String id : operations.keySet()) {
            cancel(id);
        }
        attributes = Collections.emptyMap();
    }

}
