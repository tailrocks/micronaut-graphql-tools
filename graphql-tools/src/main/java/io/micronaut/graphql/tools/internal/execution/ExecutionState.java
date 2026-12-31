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
package io.micronaut.graphql.tools.internal.execution;

import graphql.GraphQLContext;
import graphql.ExecutionInput;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.propagation.PropagatedContextElement;
import io.micronaut.graphql.tools.internal.execution.disconnect.DisconnectWatcher;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.http.context.ServerHttpRequestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * What the library knows about one execution (one HTTP request, one WebSocket operation): the propagated context
 * captured on the thread that received it, the transport, the request, the response and the connection attributes. It
 * is the one entry the library puts in the {@link GraphQLContext}, under a key of its own.
 */
@Internal
public final class ExecutionState implements GraphQLExecutionRequest {

    private static final Object KEY = new Object() {
        @Override
        public String toString() {
            return "micronaut-graphql-tools.execution-state";
        }
    };

    private static final byte RUNNING = 0;
    private static final byte CLIENT_GONE = 1;
    private static final byte TIMED_OUT = 2;

    private volatile PropagatedContext propagatedContext;
    private final GraphQLTransport transport;
    @Nullable
    private final HttpRequest<?> request;
    @Nullable
    private final MutableHttpResponse<?> response;
    private final ConvertibleValues<Object> connectionAttributes;
    @Nullable
    private final Executor requestExecutor;
    // what ended the execution before its result: one field, so that the state of a request does not grow
    private volatile byte ended;
    private volatile boolean subscription;
    private volatile boolean refusesMutations;
    @Nullable
    private DisconnectWatcher disconnectWatcher;
    private boolean watching;
    @Nullable
    private PendingStage pending;
    private int pendingCount;
    @Nullable
    private Runnable unwatch;
    @Nullable
    private final String customizer;
    private ExecutionInput executionInput;

    /**
     * Public for the benchmarks of this repository, which build an execution without the invocation; the library's
     * invocation is the only other caller.
     *
     * @param propagatedContext    the context captured when the operation arrived
     * @param transport            how the operation arrived
     * @param request              the request, or null
     * @param response             the response, or null
     * @param connectionAttributes the attributes of a WebSocket connection, else empty
     * @param requestExecutor      the executor of the operation, or null when it runs on the calling thread
     * @param customizer           the class name of the application's customizer, or null when there is none
     */
    public ExecutionState(PropagatedContext propagatedContext, GraphQLTransport transport, @Nullable HttpRequest<?> request,
                          @Nullable MutableHttpResponse<?> response, ConvertibleValues<Object> connectionAttributes,
                          @Nullable Executor requestExecutor, @Nullable String customizer) {
        this.propagatedContext = propagatedContext;
        this.transport = transport;
        this.request = request;
        this.response = response;
        this.connectionAttributes = connectionAttributes;
        this.requestExecutor = requestExecutor;
        this.customizer = customizer;
    }

    /**
     * @param context the GraphQL context of an execution
     * @return the state of that execution, or null when the library's invocation did not start it
     */
    @Nullable
    public static ExecutionState of(GraphQLContext context) {
        return context.get(KEY);
    }

    /**
     * @param context the GraphQL context of the execution that this state belongs to
     */
    public void storeIn(GraphQLContext context) {
        context.put(KEY, this);
    }

    boolean isStoredIn(GraphQLContext context) {
        return context.get(KEY) == this;
    }

    /**
     * @return the propagated context captured when the operation arrived, with the request in it and the elements that
     * {@link #addToPropagatedContext} added since
     */
    public PropagatedContext propagatedContext() {
        return propagatedContext;
    }

    /**
     * Makes the request of a context the request of the operation. Over HTTP the context of the thread already holds it. A
     * WebSocket operation has the upgrade request of its connection as its request, whatever context its thread holds: a
     * worker thread can carry the context of another request, and it is replaced.
     *
     * @param context   a context
     * @param transport the transport of the operation
     * @param request   the request of the operation, or null
     * @return the context itself when it holds the request, or a context with it in place of any other request
     */
    public static PropagatedContext withRequest(PropagatedContext context, GraphQLTransport transport, @Nullable HttpRequest<?> request) {
        if (request == null) {
            return context;
        }
        ServerHttpRequestContext held = context.find(ServerHttpRequestContext.class).orElse(null);
        if (held == null) {
            return context.plus(new ServerHttpRequestContext(request));
        }
        if (transport == GraphQLTransport.WEBSOCKET && held.httpRequest() != request) {
            return context.replace(held, new ServerHttpRequestContext(request));
        }
        return context;
    }

    /**
     * Adds an element to the propagated context of the rest of the execution: the continuations of async fields run inside
     * a context that holds it. This does not touch the current thread: the caller installs the returned context with
     * {@link PropagatedContext#propagate()}, and the thread then holds the very object that the continuations get, which
     * is what keeps an async field that is already done on the fast path of the async boundary.
     *
     * @param element what the continuations of the execution run with, for example the current span of a request
     * @return the propagated context of the execution, with the element in it
     */
    @Override
    public PropagatedContext addToPropagatedContext(PropagatedContextElement element) {
        PropagatedContext extended = propagatedContext.plus(element);
        propagatedContext = extended;
        return extended;
    }

    /**
     * @return the executor the operation hopped to, which the async boundary hands the children of an async field back
     * to when the field completes on an event-loop thread; null when the operation runs on the calling thread
     */
    @Nullable
    public Executor requestExecutor() {
        return requestExecutor;
    }

    /**
     * Marks an operation of the deprecated Apollo WebSocket protocol, which never runs a mutation: the guard against a mutation checks
     * the {@code ExecutionInput} that is executed, after the customizer of the application, so it cannot be rewritten into one.
     */
    public void refuseMutations() {
        refusesMutations = true;
    }

    /**
     * @return whether a mutation of this operation is refused
     */
    public boolean refusesMutations() {
        return refusesMutations;
    }

    @Override
    public GraphQLTransport getTransport() {
        return transport;
    }

    @Override
    @Nullable
    public HttpRequest<?> getHttpRequest() {
        return request;
    }

    @Override
    public Optional<MutableHttpResponse<?>> getHttpResponse() {
        return Optional.ofNullable(response);
    }

    /**
     * @return the HTTP response, or null when the transport has none (WebSocket)
     */
    @Nullable
    public MutableHttpResponse<?> response() {
        return response;
    }

    @Override
    public ConvertibleValues<Object> getConnectionAttributes() {
        return connectionAttributes;
    }

    /**
     * Marks the execution cancelled: its client went away (an HTTP disconnect, a WebSocket {@code complete} or close). Cancellation is
     * cooperative: a hop task that has not started is skipped, every async boundary that is still pending completes with an
     * abort, after what the library made for its field is cancelled (the coroutine of a Kotlin {@code suspend} resolver, for
     * one), while a future that the application returned is left alone, a later
     * async boundary completes with an abort and a stream is cancelled, but synchronous code that is running is never
     * interrupted. A stage that already completed is not changed.
     */
    public void cancel() {
        markCancelled();
        List<PendingStage> stages;
        synchronized (this) {
            if (pending == null) {
                return;
            }
            stages = new ArrayList<>(pendingCount);
            for (PendingStage stage = pending; stage != null; ) {
                PendingStage following = stage.next;
                stage.next = null;
                stage.previous = null;
                stage.listed = false;
                stages.add(stage);
                stage = following;
            }
            pending = null;
            pendingCount = 0;
        }
        for (PendingStage stage : stages) {
            stage.abort();
        }
    }

    /**
     * Sets the cancelled flag and nothing else: a pending stage is not aborted and no callback of the application runs, so
     * it is safe on any thread, the timer thread included. A stage that completes afterwards finds the execution
     * cancelled and aborts.
     */
    void markCancelled() {
        if (ended == RUNNING) {
            ended = CLIENT_GONE;
        }
    }

    /**
     * {@link #markCancelled()} for the timeout of the operation. The cause is recorded unless the execution was already
     * cancelled, so that the first cause stays.
     */
    void markTimedOut() {
        if (ended == RUNNING) {
            ended = TIMED_OUT;
        }
    }

    /**
     * @return whether {@code execution.timeout} ended the operation; a cancelled execution for which this is false ended
     * because its caller or client went away
     */
    public boolean isTimedOut() {
        return ended == TIMED_OUT;
    }

    /**
     * @param stage an async boundary that waits for its source
     * @return false when the execution is already cancelled, so that the stage was not registered and the caller aborts it
     */
    boolean register(PendingStage stage) {
        synchronized (this) {
            if (isCancelled()) {
                return false;
            }
            stage.next = pending;
            if (pending != null) {
                pending.previous = stage;
            }
            pending = stage;
            stage.listed = true;
            pendingCount++;
            return true;
        }
    }

    /**
     * @param stage a stage that completed, failed or was cancelled; one that is not registered is ignored
     */
    void unregister(PendingStage stage) {
        synchronized (this) {
            if (!stage.listed) {
                return;
            }
            if (stage.previous != null) {
                stage.previous.next = stage.next;
            } else {
                pending = stage.next;
            }
            if (stage.next != null) {
                stage.next.previous = stage.previous;
            }
            stage.next = null;
            stage.previous = null;
            stage.listed = false;
            pendingCount--;
        }
    }

    /**
     * @return the number of async boundaries that wait for their source; zero when the execution has its result
     */
    synchronized int pendingStages() {
        return pendingCount;
    }

    /**
     * @return whether {@link #cancel()} was called
     */
    public boolean isCancelled() {
        return ended != RUNNING;
    }

    /**
     * Marks the execution as a subscription operation: the loaders that it creates from now on have caching off.
     */
    void markSubscription() {
        subscription = true;
    }

    /**
     * @return whether the operation is a subscription, known once its root field is fetched
     */
    boolean isSubscription() {
        return subscription;
    }

    void disconnectWatcher(DisconnectWatcher watcher) {
        this.disconnectWatcher = watcher;
    }

    /**
     * Called before an operation starts, which can be long after it arrived: nothing watches its connection while it
     * waits for its executor. A connection that is closed by then cancels the execution.
     *
     * @return whether the execution is cancelled, so that the operation must not start
     */
    boolean cancelledBeforeStart() {
        DisconnectWatcher watcher = disconnectWatcher;
        if (!isCancelled() && watcher != null && watcher.isGone(request)) {
            markCancelled();
        }
        return isCancelled();
    }

    /**
     * Called when a field returned a stage that is still pending, which is the time the operation waits and the client can
     * go away. The first call starts to watch the connection of the request, when there is a watcher; a synchronous
     * operation never pays for it.
     */
    void awaitingResult() {
        if (disconnectWatcher == null) {
            return;
        }
        synchronized (this) {
            if (watching || isCancelled() || disconnectWatcher == null) {
                return;
            }
            watching = true;
            unwatch = disconnectWatcher.watch(request, this::cancel);
        }
    }

    /**
     * Called when the execution has its result: the connection is not watched any more.
     */
    void finished() {
        if (disconnectWatcher == null) {
            return;
        }
        Runnable stop;
        synchronized (this) {
            stop = unwatch;
            unwatch = null;
            disconnectWatcher = null;
        }
        if (stop != null) {
            stop.run();
        }
    }

    @Override
    public ExecutionInput getExecutionInput() {
        return executionInput;
    }

    void executionInput(ExecutionInput input) {
        this.executionInput = input;
    }

    /**
     * @return the class name of the application's {@code GraphQLExecutionInputCustomizer}, or null when there is none
     */
    @Nullable
    public String customizer() {
        return customizer;
    }

    /**
     * An async boundary of an execution that is still waiting for its source. The execution keeps its pending stages in a
     * list that runs through the stages themselves, so tracking one allocates nothing and cancelling the execution can
     * reach each of them.
     */
    abstract static class PendingStage extends CompletableFuture<Object> {

        @Nullable
        PendingStage previous;
        @Nullable
        PendingStage next;
        boolean listed;

        /**
         * Completes the stage with an abort, because its execution was cancelled, and cancels its source when the library made it.
         */
        abstract void abort();
    }
}
