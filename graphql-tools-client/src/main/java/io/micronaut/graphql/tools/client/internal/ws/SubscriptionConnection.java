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
package io.micronaut.graphql.tools.client.internal.ws;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionRejectedException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLConnectionTimeoutException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLSubscriptionOverflowException;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.scheduling.TaskScheduler;
import io.micronaut.websocket.CloseReason;
import io.micronaut.websocket.WebSocketClient;
import io.micronaut.websocket.WebSocketSession;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * One subscription over one connection: the client side of the {@code graphql-transport-ws} protocol. It is the {@link Subscription}
 * of the subscriber and the listener of the connection. It sends {@code connection_init}, waits for {@code connection_ack}, sends
 * {@code subscribe}, queues each {@code next} until the subscriber requests it and ends the stream on {@code complete}, on
 * {@code error} or on a failure.
 *
 * @param <R> the type of the data of each result
 */
@Internal
final class SubscriptionConnection<R> implements Subscription, WsListener {

    static final String ID = "1";
    static final int NORMAL = 1000;
    static final int BAD_REQUEST = 4400;
    static final int ACK_TIMEOUT = 4408;
    static final int MAX_PENDING_PONGS = 64;

    /** The longest ping message whose payload the pong repeats, in characters; it bounds what the unflushed replies hold. */
    static final int MAX_ECHOED_PING_LENGTH = 64 * 1024;

    private static final String PONG = "{\"type\":\"pong\"}";
    private static final String COMPLETE = "{\"id\":\"" + ID + "\",\"type\":\"complete\"}";

    private enum State { CONNECTING, AWAITING_ACK, ACTIVE, DONE }

    private final WebSocketClient client;
    private final MutableHttpRequest<?> handshake;
    private final GraphQLCodec codec;
    private final TaskScheduler scheduler;
    private final Duration ackTimeout;
    /** The time without a frame after which the HTTP client closes the connection itself, or zero when it never does. */
    private final long idleNanos;
    private final int maxPendingResults;
    private final String initMessage;
    private final String subscribeMessage;
    private final Function<JsonNode, GraphQLResponse<R>> decoder;
    private final Subscriber<? super GraphQLResponse<R>> subscriber;

    private final ArrayDeque<GraphQLResponse<R>> queue = new ArrayDeque<>();
    private final HandshakeAbandonment abandonment = new HandshakeAbandonment();
    private final AtomicLong requested = new AtomicLong();
    private final AtomicInteger wip = new AtomicInteger();
    private final AtomicInteger pendingPongs = new AtomicInteger();
    private volatile boolean done;
    private volatile Throwable failure;
    private volatile boolean cancelled;
    private volatile boolean immediateFailure;
    private volatile boolean terminated;

    private State state = State.CONNECTING;
    private WebSocketSession session;
    private ScheduledFuture<?> timer;
    /** When the last message was received or sent, as {@link System#nanoTime()}. */
    private volatile long lastMessage;
    private ScheduledFuture<?> graceTimer;
    private Subscription connecting;
    private boolean handshakeSettled;
    private boolean handshakeAborted;
    private final AbandonedHandshakes.Endpoint endpoint;
    private @Nullable Runnable uncount;

    SubscriptionConnection(WebSocketClient client, MutableHttpRequest<?> handshake, GraphQLCodec codec, TaskScheduler scheduler, Duration ackTimeout,
                           @Nullable Duration idleTimeout, int maxPendingResults, String initMessage, String subscribeMessage,
                           Function<JsonNode, GraphQLResponse<R>> decoder, Subscriber<? super GraphQLResponse<R>> subscriber,
                           AbandonedHandshakes.Endpoint endpoint) {
        this.endpoint = endpoint;
        this.client = client;
        this.handshake = handshake;
        this.codec = codec;
        this.scheduler = scheduler;
        this.ackTimeout = ackTimeout;
        // whole milliseconds, as the idle handler of the HTTP client counts them: below one it installs no timer
        this.idleNanos = idleTimeout == null ? 0 : TimeUnit.MILLISECONDS.toNanos(Math.max(0, idleTimeout.toMillis()));
        this.maxPendingResults = maxPendingResults;
        this.initMessage = initMessage;
        this.subscribeMessage = subscribeMessage;
        this.decoder = decoder;
        this.subscriber = subscriber;
    }

    void start() {
        try {
            synchronized (this) {
                if (state != State.CONNECTING) {
                    // the subscriber ended the stream in onSubscribe: no handshake starts, and no timer holds the connection
                    return;
                }
                timer = scheduler.schedule(ackTimeout, this::handshakeTimedOut);
            }
            handshake.setAttribute(HandshakeAbandonment.ATTRIBUTE, abandonment);
            client.connect(GraphQLWsEndpoint.class, handshake).subscribe(new Handshake());
        } catch (RuntimeException e) {
            finish(Failures.handshake(e));
        }
    }

    @Override
    public void request(long n) {
        if (n <= 0) {
            invalidRequest(new IllegalArgumentException("Reactive Streams rule 3.9: the demand must be positive, but it was " + n));
            return;
        }
        for (;;) {
            long current = requested.get();
            long next = current + n < 0 ? Long.MAX_VALUE : current + n;
            if (requested.compareAndSet(current, next)) {
                break;
            }
        }
        drain();
    }

    @Override
    public void cancel() {
        State previous;
        WebSocketSession current;
        synchronized (this) {
            if (cancelled || immediateFailure || terminated) {
                return;
            }
            cancelled = true;
            previous = state;
            state = State.DONE;
            cancelTimer();
            queue.clear();
            current = session;
        }
        if (previous == State.DONE) {
            return;
        }
        if (current != null) {
            if (previous == State.ACTIVE) {
                send(current, COMPLETE);
            }
            close(current, new CloseReason(NORMAL, "Subscription cancelled"));
        } else {
            abandonHandshake(new CloseReason(NORMAL, "Subscription cancelled"));
        }
    }

    @Override
    public void onOpen(WebSocketSession opened) {
        boolean stopped;
        synchronized (this) {
            stopped = state != State.CONNECTING;
            if (!stopped) {
                session = opened;
                state = State.AWAITING_ACK;
                cancelTimer();
                timer = scheduler.schedule(ackTimeout, this::ackTimedOut);
            }
        }
        if (stopped) {
            close(opened, new CloseReason(NORMAL, "Subscription cancelled"));
            return;
        }
        send(opened, initMessage);
    }

    @Override
    public void onMessage(String message) {
        lastMessage = System.nanoTime();
        try {
            JsonNode root = codec.readTree(message);
            JsonNode type = root.isObject() ? root.get("type") : null;
            if (type == null || !type.isString()) {
                protocolViolation("The message has no type");
                return;
            }
            switch (type.getStringValue()) {
                case "connection_ack" -> acknowledged();
                case "next" -> next(root);
                case "error" -> error(root);
                case "complete" -> {
                    if (ours(root)) {
                        WebSocketSession current;
                        boolean awaitingAck;
                        synchronized (this) {
                            current = session;
                            awaitingAck = state == State.AWAITING_ACK;
                        }
                        if (awaitingAck && finish(State.AWAITING_ACK,
                                new GraphQLSubscriptionException("A complete message arrived before connection_ack", BAD_REQUEST, null))) {
                            close(current, new CloseReason(BAD_REQUEST, "Invalid message"));
                        } else if (finish(State.ACTIVE, null)) {
                            closeNormally();
                        }
                    }
                }
                case "ping" -> reply(pong(message.length() > MAX_ECHOED_PING_LENGTH ? null : root.get("payload")));
                case "pong" -> {
                }
                default -> protocolViolation("The message type " + type.getStringValue() + " is not part of the protocol");
            }
        } catch (GraphQLClientException e) {
            fatal(e);
        }
    }

    @Override
    public void onClose(CloseReason reason) {
        State current;
        synchronized (this) {
            current = state;
        }
        if (current == State.DONE) {
            return;
        }
        int code = reason.getCode();
        String text = reason.getReason();
        if (code == GraphQLConnectionRejectedException.CLOSE_CODE) {
            finish(new GraphQLConnectionRejectedException(text));
        } else if (code == NORMAL && current == State.ACTIVE) {
            // the HTTP client closes a connection that was idle too long with the same code, and reports it here like a close of the server
            finish(idleNanos > 0 && System.nanoTime() - lastMessage >= idleNanos ? idleFailure() : null);
        } else {
            finish(new GraphQLSubscriptionException("The server closed the connection with the close code " + code
                    + (text == null || text.isEmpty() ? "" : ": " + text), code, text));
        }
    }

    private GraphQLTransportException idleFailure() {
        return new GraphQLTransportException("The connection timed out: nothing was received or sent for the read-idle-timeout of the HTTP client ("
                + Duration.ofNanos(idleNanos) + "), and the server did not complete the subscription", GraphQLTransportException.NO_STATUS, null,
                true, null);
    }

    @Override
    public void onError(Throwable error) {
        fatal(Failures.transport(error));
    }

    private void acknowledged() {
        WebSocketSession current;
        synchronized (this) {
            if (state != State.AWAITING_ACK) {
                return;
            }
            cancelTimer();
            state = State.ACTIVE;
            current = session;
        }
        send(current, subscribeMessage);
    }

    private void next(JsonNode root) {
        if (!ours(root) || !isActive()) {
            return;
        }
        JsonNode payload = root.get("payload");
        if (payload == null || !payload.isObject()) {
            throw new GraphQLClientException(GraphQLClientException.DECODE_ERROR, "A next message has no payload object");
        }
        GraphQLResponse<R> response = decoder.apply(payload);
        WebSocketSession current = null;
        boolean overflow = false;
        synchronized (this) {
            if (state != State.ACTIVE) {
                return;
            }
            if (queue.size() >= maxPendingResults) {
                current = session;
                selectImmediateFailureLocked(new GraphQLSubscriptionOverflowException(maxPendingResults));
                overflow = true;
            } else {
                queue.addLast(response);
            }
        }
        if (overflow) {
            close(current, new CloseReason(GraphQLSubscriptionOverflowException.CLOSE_CODE, "Pending result limit exceeded"));
            drain();
            return;
        }
        drain();
    }

    private void error(JsonNode root) {
        if (!ours(root)) {
            return;
        }
        JsonNode payload = root.get("payload");
        if (finish(new GraphQLErrorsException(payload == null ? java.util.List.of() : codec.decodeErrors(payload), null))) {
            closeNormally();
        }
    }

    private boolean ours(JsonNode root) {
        JsonNode id = root.get("id");
        return id != null && ID.equals(id.coerceStringValue());
    }

    private boolean isActive() {
        synchronized (this) {
            return state == State.ACTIVE;
        }
    }

    private void protocolViolation(String reason) {
        WebSocketSession current;
        synchronized (this) {
            current = session;
        }
        if (finish(new GraphQLSubscriptionException(reason, BAD_REQUEST, null))) {
            if (current != null) {
                close(current, new CloseReason(BAD_REQUEST, "Invalid message"));
            }
        }
    }

    /**
     * The handshake did not complete in time: no session exists yet, so the handshake is abandoned instead of closed. It is not cancelled
     * at once: a handshake that completes within the grace period is closed with the timeout code.
     */
    private void handshakeTimedOut() {
        synchronized (this) {
            if (state != State.CONNECTING) {
                return;
            }
            state = State.DONE;
            cancelTimer();
            failure = new GraphQLConnectionTimeoutException(ackTimeout);
            done = true;
        }
        // before the failure is signalled: the subscriber can react to it at once, and a handshake that completes in the meantime must
        // find the timeout code, not the code of a cancel that this signal provokes
        abandonHandshake(new CloseReason(ACK_TIMEOUT, "Connection initialisation timeout"));
        drain();
    }

    private void ackTimedOut() {
        WebSocketSession current;
        synchronized (this) {
            current = session;
        }
        if (finish(State.AWAITING_ACK, new GraphQLConnectionTimeoutException(ackTimeout))) {
            close(current, new CloseReason(ACK_TIMEOUT, "Connection initialisation timeout"));
        }
    }

    private void fatal(Throwable e) {
        WebSocketSession current;
        boolean active;
        synchronized (this) {
            if (cancelled || state == State.DONE) {
                return;
            }
            current = session;
            active = state == State.ACTIVE;
        }
        if (!finish(e)) {
            return;
        }
        if (current != null) {
            if (active) {
                send(current, COMPLETE);
            }
            close(current, new CloseReason(NORMAL, "Subscription failed"));
        }
    }

    private void closeNormally() {
        WebSocketSession current;
        synchronized (this) {
            current = session;
        }
        close(current, new CloseReason(NORMAL, "Subscription ended"));
    }

    private String pong(@Nullable JsonNode payload) {
        if (payload == null || payload.isNull()) {
            return PONG;
        }
        return "{\"type\":\"pong\",\"payload\":" + codec.writeTree(payload) + "}";
    }

    private void reply(String message) {
        WebSocketSession current;
        synchronized (this) {
            current = session;
        }
        if (current == null || !current.isOpen()) {
            return;
        }
        if (pendingPongs.incrementAndGet() > MAX_PENDING_PONGS) {
            pendingPongs.decrementAndGet();
            if (finish(new GraphQLSubscriptionException("The unflushed pong replies exceeded the limit of " + MAX_PENDING_PONGS,
                    GraphQLSubscriptionOverflowException.CLOSE_CODE, "Pending pong limit exceeded"))) {
                close(current, new CloseReason(GraphQLSubscriptionOverflowException.CLOSE_CODE, "Pending pong limit exceeded"));
            }
            return;
        }
        lastMessage = System.nanoTime();
        try {
            current.sendAsync(message).whenComplete((sent, error) -> {
                pendingPongs.decrementAndGet();
                if (error != null) {
                    fatal(Failures.transport(error));
                }
            });
        } catch (RuntimeException e) {
            pendingPongs.decrementAndGet();
            fatal(Failures.transport(e));
        }
    }

    private void send(@Nullable WebSocketSession current, String message) {
        if (current == null || !current.isOpen()) {
            return;
        }
        lastMessage = System.nanoTime();
        try {
            current.sendAsync(message).whenComplete((sent, error) -> {
                if (error != null) {
                    fatal(Failures.transport(error));
                }
            });
        } catch (RuntimeException e) {
            fatal(Failures.transport(e));
        }
    }

    private static void close(@Nullable WebSocketSession current, CloseReason reason) {
        if (current != null && current.isOpen()) {
            try {
                current.close(reason);
            } catch (RuntimeException e) {
                // the connection is gone already
            }
        }
    }

    private void cancelTimer() {
        if (timer != null) {
            timer.cancel(false);
            timer = null;
        }
    }

    /**
     * Ends the stream: the results that are queued are delivered first, then the completion or the failure.
     */
    private boolean finish(@Nullable Throwable error) {
        return finish(null, error);
    }

    /**
     * Ends the stream when the connection is in the expected state, or in any state but the end when none is given. The check and the
     * change of state are one step, so a timeout cannot end a connection that has just been acknowledged.
     *
     * @return whether this call ended the stream
     */
    private boolean finish(@Nullable State expected, @Nullable Throwable error) {
        synchronized (this) {
            if (state == State.DONE || expected != null && state != expected) {
                return false;
            }
            state = State.DONE;
            cancelTimer();
            failure = error;
            done = true;
        }
        drain();
        return true;
    }

    private void invalidRequest(Throwable error) {
        WebSocketSession current;
        boolean active;
        boolean cleanup;
        synchronized (this) {
            if (cancelled || immediateFailure || terminated) {
                return;
            }
            cleanup = state != State.DONE;
            active = state == State.ACTIVE;
            current = session;
            selectImmediateFailureLocked(error);
        }
        if (cleanup) {
            if (current != null) {
                if (active) {
                    send(current, COMPLETE);
                }
                close(current, new CloseReason(NORMAL, "Subscription failed"));
            } else {
                abandonHandshake(new CloseReason(NORMAL, "Subscription failed"));
            }
        }
        drain();
    }

    private void cancelAfterSubscriberFailure() {
        WebSocketSession current;
        State previous;
        synchronized (this) {
            previous = state;
            state = State.DONE;
            cancelTimer();
            queue.clear();
            current = session;
        }
        if (current != null) {
            if (previous == State.ACTIVE) {
                send(current, COMPLETE);
            }
            close(current, new CloseReason(NORMAL, "Subscription cancelled"));
        } else {
            abandonHandshake(new CloseReason(NORMAL, "Subscription cancelled"));
        }
    }

    /**
     * Ends a handshake that has no session yet: the endpoint is told, so that it closes the socket when the handshake completes. The
     * pending connect is not cancelled, because cancelling it aborts the socket and the server would not see the close code. A grace
     * timer of the length of the ack timeout bounds the wait instead: a handshake that is still pending when it fires is cancelled, or,
     * where the cancel would not close the socket, counted in {@link AbandonedHandshakes} until it ends.
     */
    private void abandonHandshake(CloseReason reason) {
        if (!abandonment.abandon(reason)) {
            return;
        }
        synchronized (this) {
            if (!handshakeSettled) {
                graceTimer = scheduler.schedule(ackTimeout, this::graceExpired);
            }
        }
    }

    /**
     * The grace period of an abandoned handshake is over. The state of the abandonment decides, in one step, whether the handshake is
     * still pending: a session that opened before is closed already, and one that opens later is closed by the endpoint.
     */
    private void graceExpired() {
        Subscription pending;
        synchronized (this) {
            graceTimer = null;
            if (handshakeSettled || !abandonment.expire()) {
                return;
            }
            if (!AbandonedHandshakes.CANCEL_CLOSES_THE_CONNECT) {
                // not cancelled: the cancel would not close the socket, and it would hide the end of the handshake from this connection
                uncount = endpoint.add();
                return;
            }
            handshakeAborted = true;
            pending = connecting;
        }
        if (pending != null) {
            pending.cancel();
        }
    }

    /**
     * The connect completed, with an endpoint or with a failure: nothing is pending any more, so the grace timer is not needed.
     */
    private void handshakeSettled() {
        synchronized (this) {
            handshakeSettled = true;
            if (graceTimer != null) {
                graceTimer.cancel(false);
                graceTimer = null;
            }
            if (uncount != null) {
                uncount.run();
                uncount = null;
            }
        }
    }

    private void selectImmediateFailureLocked(Throwable error) {
        state = State.DONE;
        cancelTimer();
        failure = error;
        done = true;
        immediateFailure = true;
        queue.clear();
    }

    private void drain() {
        if (wip.getAndIncrement() != 0) {
            return;
        }
        int missed = 1;
        for (;;) {
            long limit = requested.get();
            long emitted = 0;
            for (;;) {
                GraphQLResponse<R> item;
                Throwable terminalError = null;
                boolean terminal = false;
                boolean stopped;
                synchronized (this) {
                    stopped = cancelled || terminated;
                    if (stopped) {
                        queue.clear();
                        item = null;
                    } else if (immediateFailure) {
                        queue.clear();
                        terminated = true;
                        item = null;
                        terminal = true;
                        terminalError = failure;
                    } else {
                        item = emitted == limit ? null : queue.pollFirst();
                        if (item == null && done && queue.isEmpty()) {
                            terminated = true;
                            terminal = true;
                            terminalError = failure;
                        }
                    }
                }
                if (stopped) {
                    if (emitted != 0 && limit != Long.MAX_VALUE) {
                        requested.addAndGet(-emitted);
                    }
                    return;
                }
                if (terminal) {
                    if (emitted != 0 && limit != Long.MAX_VALUE) {
                        requested.addAndGet(-emitted);
                    }
                    if (terminalError == null) {
                        subscriber.onComplete();
                    } else {
                        subscriber.onError(terminalError);
                    }
                    return;
                }
                if (item == null) {
                    break;
                }
                try {
                    subscriber.onNext(item);
                } catch (Throwable e) {
                    // Reactive Streams rule 2.13: a subscriber that throws from onNext has cancelled; end the connection
                    cancelled = true;
                    cancelAfterSubscriberFailure();
                    return;
                }
                emitted++;
            }
            if (emitted != 0 && limit != Long.MAX_VALUE) {
                requested.addAndGet(-emitted);
            }
            missed = wip.addAndGet(-missed);
            if (missed == 0) {
                return;
            }
        }
    }

    private final class Handshake implements Subscriber<GraphQLWsEndpoint> {

        @Override
        public void onSubscribe(Subscription s) {
            // not cancelled when the subscription ended: cancelling the connect aborts the socket on Micronaut 5, and the close code that
            // the server sees (1000 after a cancel, 4408 after a timeout) is the contract. A handshake that completes after the end of
            // the subscription is closed by the abandonment; one that is still pending after the grace period is aborted or counted.
            boolean abort;
            synchronized (SubscriptionConnection.this) {
                connecting = s;
                abort = handshakeAborted;
            }
            if (abort) {
                s.cancel();
            } else {
                s.request(1);
            }
        }

        @Override
        public void onNext(GraphQLWsEndpoint endpoint) {
            handshakeSettled();
            endpoint.attach(SubscriptionConnection.this);
        }

        @Override
        public void onError(Throwable error) {
            handshakeSettled();
            finish(Failures.handshake(error));
        }

        @Override
        public void onComplete() {
        }
    }
}
