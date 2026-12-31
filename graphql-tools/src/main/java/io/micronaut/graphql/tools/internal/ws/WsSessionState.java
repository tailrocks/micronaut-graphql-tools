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
import io.micronaut.http.HttpRequest;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketSession;
import org.jspecify.annotations.Nullable;
import reactor.core.Disposable;

import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import java.time.Duration;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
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
    /** How many messages may wait for the decision of the interceptors at once; a client that sends more is closed. */
    static final int MAX_WAITING = 64;
    /** The answers that may wait are closed at once at this multiple of the bound, when a server does not stop reading. */
    static final int HARD_BOUND_FACTOR = 4;

    private static final Logger LOG = LoggerFactory.getLogger(WsSessionState.class);
    private static final CloseReason UNREAD = new CloseReason(1008, "Answers are not read.");

    private static final CloseReason INIT_TIMEOUT = new CloseReason(4408, "Connection initialisation timeout.");

    /** The value of {@link #unansweredSince} when every ping was answered. */
    private static final long NONE = Long.MIN_VALUE;

    /** The value of {@link #unansweredSince} once the connection was judged dead: a late message cannot revive it. */
    private static final long EXPIRED = Long.MIN_VALUE + 1;

    private final HttpRequest<?> upgradeRequest;
    private final AtomicBoolean initReceived = new AtomicBoolean();
    /** Of each operation in {@link #operations}, what completes once nothing of it runs any more. */
    private final ConcurrentHashMap<Disposable, CompletableFuture<Void>> ends = new ConcurrentHashMap<>();
    /** The operations that have left {@link #operations} and still run: they count against the limit. */
    private final AtomicInteger leftRunning = new AtomicInteger();
    private final ConcurrentHashMap<String, Disposable> operations = new ConcurrentHashMap<>();
    private volatile boolean acknowledged;
    private volatile boolean closed;
    private volatile boolean keepAlive;
    private volatile Map<String, Object> attributes = Collections.emptyMap();
    private volatile @Nullable Future<?> initTimeout;
    private volatile @Nullable Future<?> keepAliveTimer;
    private final AtomicLong unansweredSince = new AtomicLong(NONE);
    /** The Apollo protocol only: completes with whether the messages so far were accepted; the next message waits for it. */
    private volatile CompletableFuture<Boolean> inbound = CompletableFuture.completedFuture(true);
    /** The decisions that are not made yet; {@link #close()} settles them, so that the waiting messages do not outlive the connection. */
    private final Set<CompletableFuture<Boolean>> undecided = ConcurrentHashMap.newKeySet();
    private final AtomicInteger waiting = new AtomicInteger();

    private final WebSocketSession session;
    private final TaskScheduler scheduler;
    private final GraphQLToolsConfiguration.WsConfiguration limits;
    /** Guards {@link #unsent}, {@link #holds}, {@link #drained} and {@link #unsentTimer}; nothing that blocks runs under it. */
    private final Object writes = new Object();
    private long unsent;
    /** The work for single messages that waits for a thread: the reading is paused while there is some. */
    private int holds;
    @Nullable
    private CompletableFuture<Void> drained;
    @Nullable
    private Future<?> unsentTimer;
    /** Counts the timers, so that one that already runs when it is cancelled closes nothing. */
    private long unsentTimers;

    WsSessionState(HttpRequest<?> upgradeRequest, WebSocketSession session, TaskScheduler scheduler,
                   GraphQLToolsConfiguration.WsConfiguration limits) {
        this.upgradeRequest = upgradeRequest;
        this.session = session;
        this.scheduler = scheduler;
        this.limits = limits;
    }

    /**
     * Writes a message of this connection and counts its characters until the write ends.
     *
     * @param session the session of the connection
     * @param text    the message
     * @return completes when the message is written; cancelling it does not stop the write, so the count stays true
     */
    static Mono<Void> write(WebSocketSession session, String text) {
        WsSessionState state = session.get(KEY, WsSessionState.class).orElse(null);
        if (state == null || state.limits.getMaxUnsentCharacters() == 0) {
            return Mono.from(session.send(text)).then();
        }
        // asked for now, so that a session that throws does it to the caller; nothing is sent before the subscription
        Publisher<String> sending = session.send(text);
        return Mono.defer(() -> {
            state.queued(text.length());
            CompletableFuture<Void> written;
            try {
                written = Mono.from(sending).then().toFuture();
            } catch (RuntimeException e) {
                state.written(text.length());
                return Mono.error(e);
            }
            // the stage after the count: what follows the write queues the next one, which must not count this one
            return Mono.fromFuture(written.whenComplete((done, failure) -> state.written(text.length())), true);
        });
    }

    /**
     * Pauses the reading of a connection, see {@link #readGate}, for work that waits for a thread: without it one client
     * could submit any number of such tasks.
     *
     * @param session the session of the connection
     * @return ends the pause; run it once, when the work has run or is dropped
     */
    static Runnable holdReading(WebSocketSession session) {
        WsSessionState state = session.get(KEY, WsSessionState.class).orElse(null);
        if (state == null) {
            return () -> { };
        }
        synchronized (state.writes) {
            state.holds++;
        }
        return state::released;
    }

    private void released() {
        CompletableFuture<Void> waiting = null;
        synchronized (writes) {
            if (--holds == 0 && !overBound()) {
                waiting = drained;
                drained = null;
            }
        }
        if (waiting != null) {
            waiting.complete(null);
        }
    }

    /**
     * @return {@code null} while the unwritten answers are within the bound and nothing holds the reading; otherwise completes
     * when that is so again, or when the connection closes. A message handler that returns it makes the server stop reading
     * from the connection meanwhile.
     */
    @Nullable
    Publisher<Void> readGate() {
        synchronized (writes) {
            if (closed || !overBound() && holds == 0) {
                return null;
            }
            if (drained == null) {
                drained = new CompletableFuture<>();
            }
            return Mono.fromFuture(drained, true);
        }
    }

    private boolean overBound() {
        int bound = limits.getMaxUnsentCharacters();
        return bound > 0 && unsent > bound;
    }

    private void queued(int length) {
        boolean tooMuch;
        synchronized (writes) {
            unsent += length;
            if (closed || !overBound()) {
                return;
            }
            // one long answer alone is not a client that does not read
            tooMuch = unsent > (long) limits.getMaxUnsentCharacters() * HARD_BOUND_FACTOR && unsent > length;
            if (unsentTimer == null && !tooMuch) {
                long timer = ++unsentTimers;
                unsentTimer = scheduler.schedule(limits.getUnsentTimeout(), () -> closeIfStillOverBound(timer));
            }
        }
        if (tooMuch) {
            closeUnread();
        }
    }

    private void written(int length) {
        CompletableFuture<Void> waiting = null;
        synchronized (writes) {
            unsent -= length;
            if (!overBound()) {
                cancelUnsentTimer();
                if (holds == 0) {
                    waiting = drained;
                    drained = null;
                }
            }
        }
        if (waiting != null) {
            waiting.complete(null);
        }
    }

    private void cancelUnsentTimer() {
        if (unsentTimer != null) {
            unsentTimer.cancel(false);
            unsentTimer = null;
        }
    }

    private void closeIfStillOverBound(long timer) {
        synchronized (writes) {
            if (timer != unsentTimers) {
                return;
            }
            unsentTimer = null;
            if (!overBound()) {
                return;
            }
        }
        closeUnread();
    }

    private void closeUnread() {
        if (closed) {
            return;
        }
        LOG.warn("The client of a WebSocket connection does not read its answers, so the connection is closed");
        // the session first: a frame that waits for the reading to go on must find the connection closing
        session.close(UNREAD);
        close();
    }

    HttpRequest<?> upgradeRequest() {
        return upgradeRequest;
    }

    /** @return true for the first {@code connection_init} of the connection, false for every later one */
    boolean firstInit() {
        return initReceived.compareAndSet(false, true);
    }

    /**
     * Bounds the wait for {@code connection_init}, for both sub-protocols: when the wait passes and the connection is neither
     * acknowledged nor closed, the connection is closed with {@code 4408}. The caller cancels the timer when the connection is
     * decided or closed or, for the Apollo protocol without an interceptor, on the first valid {@code start}.
     *
     * @param scheduler schedules the timeout
     * @param wait      how long the client may take
     * @param session   the session to close
     */
    void startInitTimeout(TaskScheduler scheduler, Duration wait, WebSocketSession session) {
        Future<?> timeout = scheduler.schedule(wait, () -> {
            if (!acknowledged && !closed) {
                // the state first: an interceptor that accepts now must find the connection closed, as it does after onClose
                close();
                session.close(INIT_TIMEOUT);
            }
        });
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

    /**
     * Holds back every message that arrives after this point until the decision is made, and drops them when it is a rejection.
     * The Apollo client sends {@code start} right after {@code connection_init}, without waiting for the acknowledgement, and the
     * decision may take a blocking call, so the order of the messages of the connection is kept by a chain. Only the thread that
     * reads the messages of the connection calls it.
     *
     * @param decision completes with whether the connection is accepted; {@link #close()} completes it with {@code false}
     */
    void awaitDecision(CompletableFuture<Boolean> decision) {
        undecided.add(decision);
        decision.whenComplete((accepted, failure) -> undecided.remove(decision));
        inbound = inbound.thenCompose(accepted -> accepted ? decision : CompletableFuture.completedFuture(false));
        if (closed) {
            decision.complete(false);
        }
    }

    /**
     * Runs the action once the decision of every earlier {@code connection_init} is made, at once when none is pending; an action
     * after a rejection, or after the connection closed, never runs. Whatever the action throws, an {@link Error} included, is handed to {@code failure} and drops the
     * messages after it, so the chain of the connection never ends exceptionally with no one told. Nothing is rethrown: the action runs
     * in a stage of a {@link CompletableFuture}, which would keep a {@link Throwable} that escapes it and show it to no one.
     *
     * @param action  handles one message
     * @param failure receives the {@link Throwable} of the action
     * @return false when {@value #MAX_WAITING} messages already wait for the decision, so this one was not taken and the caller
     * closes the connection; true when it was taken, also when the connection is closed and it is dropped
     */
    boolean afterDecision(Runnable action, Consumer<Throwable> failure) {
        if (closed) {
            return true;
        }
        if (waiting.incrementAndGet() > MAX_WAITING) {
            waiting.decrementAndGet();
            return false;
        }
        inbound = inbound.thenApply(accepted -> {
            waiting.decrementAndGet();
            // close() may run after the decision was made as an acceptance and before this stage, so the state is read again here
            if (!accepted || closed) {
                return false;
            }
            try {
                action.run();
                return true;
            } catch (Throwable t) {
                failure.accept(t);
                return false;
            }
        });
        return true;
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
        if (maxOperations > 0 && operations.size() + leftRunning.get() >= maxOperations && !operations.containsKey(id)) {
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
        if (operations.remove(id, handle)) {
            left(handle);
        }
    }

    /**
     * Says when the execution of an operation really ends, which can be after the client stopped it or after its answer: a
     * resolver that runs is not interrupted.
     *
     * @param handle the handle of the operation
     * @param ended  completes once nothing of the execution runs
     */
    void runsUntil(Disposable handle, CompletableFuture<Void> ended) {
        ends.put(handle, ended);
    }

    private void left(Disposable handle) {
        CompletableFuture<Void> ended = ends.remove(handle);
        if (ended != null && !ended.isDone()) {
            leftRunning.incrementAndGet();
            ended.whenComplete((done, failure) -> leftRunning.decrementAndGet());
        }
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
            left(handle);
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

    /** Closes the state: the decisions that are pending are settled with a rejection, so the messages that wait for them are dropped and released now. */
    void close() {
        closed = true;
        for (CompletableFuture<Boolean> decision : undecided) {
            decision.complete(false);
        }
        cancelInitTimeout();
        cancelKeepAlive();
        CompletableFuture<Void> waiting;
        synchronized (writes) {
            cancelUnsentTimer();
            waiting = drained;
            drained = null;
        }
        if (waiting != null) {
            waiting.complete(null);
        }
        for (String id : operations.keySet()) {
            cancel(id);
        }
        attributes = Collections.emptyMap();
    }

}
