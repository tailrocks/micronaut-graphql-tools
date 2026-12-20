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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;
import java.util.function.Consumer;

/**
 * One call: it subscribes to the single HTTP response, classifies it and completes with what its {@link Outcome} says, or with the
 * exception that {@link GraphQLResponse#dataOrThrow()} throws. Cancelling it cancels the HTTP call.
 *
 * @param <R> the type of the result
 */
@Internal
class Call<R> extends CompletableFuture<R> implements Subscriber<HttpResponse<byte[]>> {

    /**
     * The outcome that has claimed the call: {@code null} while it is open, the timeout once the deadline claimed it, or
     * {@link #RESPONDED} once what the transport delivered claimed it. Exactly one of the two claims it, so that a response that was
     * still being read when the deadline fired does not complete the call after its deadline.
     */
    private static final AtomicReferenceFieldUpdater<Call, Throwable> EXPIRY =
            AtomicReferenceFieldUpdater.newUpdater(Call.class, Throwable.class, "expiry");

    /** The claim of the transport's outcome. */
    private static final Throwable RESPONDED = new Throwable("responded", null, false, false) { };

    private final GraphQLCodec codec;
    private final Argument<?> responseType;
    private final boolean unwrap;
    private final boolean failOnErrorStatus;
    private final Outcome outcome;
    private final Consumer<HttpHeaders> responseHeadersObserver;
    private volatile Subscription subscription;
    private volatile Throwable expiry;

    Call(GraphQLCodec codec, Argument<?> responseType, boolean unwrap, boolean failOnErrorStatus, Outcome outcome,
         @Nullable Consumer<HttpHeaders> responseHeadersObserver) {
        this.responseHeadersObserver = responseHeadersObserver;
        this.codec = codec;
        this.responseType = responseType;
        this.unwrap = unwrap;
        this.failOnErrorStatus = failOnErrorStatus;
        this.outcome = outcome;
    }

    @Override
    public void onSubscribe(Subscription s) {
        subscription = s;
        if (isDone() || expiry != null) {
            s.cancel();
        } else {
            s.request(1);
        }
    }

    @Override
    public void onNext(HttpResponse<byte[]> response) {
        if (expiry != null) {
            return;
        }
        try {
            observe(response);
            if (isDone()) {
                return;
            }
            finish(ResponseClassifier.classify(codec, responseType, unwrap, failOnErrorStatus, response, response.body()));
        } catch (Throwable e) {
            failFromTransport(e);
        }
    }

    @Override
    public void onError(Throwable failure) {
        if (expiry != null) {
            return;
        }
        try {
            if (failure instanceof HttpClientResponseException e && e.getResponse() != null) {
                HttpResponse<?> response = e.getResponse();
                observe(response);
                if (isDone()) {
                    return;
                }
                byte[] body = response.getBody(byte[].class).orElse(null);
                finish(ResponseClassifier.classify(codec, responseType, unwrap, failOnErrorStatus, response, body));
            } else {
                if (isDone()) {
                    return;
                }
                failFromTransport(ResponseClassifier.transportFailure(failure));
            }
        } catch (Throwable e) {
            failFromTransport(e);
        }
    }

    void observe(HttpResponse<?> response) {
        if (responseHeadersObserver != null) {
            responseHeadersObserver.accept(response.getHeaders());
        }
    }

    /**
     * Fails the call and, when this failure is the one that completed it, cancels the HTTP call. A failure that arrives after another
     * completion changes nothing.
     *
     * @param failure the failure
     */
    void failSynchronously(Throwable failure) {
        if (!fail(failure)) {
            return;
        }
        Subscription current = subscription;
        if (current != null) {
            try {
                current.cancel();
            } catch (Throwable cancelFailure) {
                if (cancelFailure != failure) {
                    failure.addSuppressed(cancelFailure);
                }
            }
        }
    }

    /**
     * Ends the call at its deadline. The caller, usually the shared timer of the JDK, only marks the call: from then on whatever the
     * transport delivers is ignored, so that the timeout, not a cancellation or a late response, is how the call ends. Cancelling the HTTP
     * call, which is the transport's code and may block, and then failing the call, which runs the continuations of the caller and the
     * observers, are one task of the executor. When the executor cannot run it, for example because no thread can be created, the task runs
     * on the calling thread instead, so that the call never stays open.
     *
     * @param failure  the timeout
     * @param executor runs the cancel and the completion of the call
     */
    void expire(Throwable failure, Executor executor) {
        if (!EXPIRY.compareAndSet(this, null, failure)) {
            // what the transport delivered claimed the call first
            return;
        }
        Runnable ending = () -> {
            if (isDone()) {
                return;
            }
            try {
                cancelSubscription();
            } catch (Throwable cancelFailure) {
                failure.addSuppressed(cancelFailure);
            }
            fail(failure);
        };
        try {
            executor.execute(ending);
        } catch (Throwable refused) {
            failure.addSuppressed(refused);
            ending.run();
        }
    }

    @SuppressWarnings("unchecked")
    private void finish(GraphQLResponse<?> response) {
        Object result = switch (outcome) {
            case RESPONSE -> response;
            case DATA -> response.dataOrThrow();
            case NOTHING -> {
                response.dataOrThrow();
                yield null;
            }
        };
        if (claimForTransport()) {
            completeResponse((R) result, response.errors().isEmpty() ? GraphQLClientOutcome.SUCCESS : GraphQLClientOutcome.ERROR);
        }
    }

    /**
     * Claims the call for what the transport delivered, after the response was read and decoded.
     *
     * @return false when the deadline claimed the call first, and what the transport delivered is then dropped
     */
    private boolean claimForTransport() {
        return EXPIRY.compareAndSet(this, null, RESPONDED);
    }

    private void failFromTransport(Throwable failure) {
        if (claimForTransport()) {
            fail(failure);
        }
    }

    @Override
    public void onComplete() {
        if (isDone() || expiry != null) {
            return;
        }
        failFromTransport(new GraphQLTransportException("The server sent no response", GraphQLTransportException.NO_STATUS, null, false, null));
    }

    CompletableFuture<R> resultFuture() {
        return this;
    }

    private boolean fail(Throwable failure) {
        return completeExceptionally(failure);
    }

    boolean completeResponse(R result, GraphQLClientOutcome requestOutcome) {
        return super.complete(result);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        boolean cancelled = super.cancel(mayInterruptIfRunning);
        if (cancelled) {
            cancelSubscription();
        }
        return cancelled;
    }

    final void cancelSubscription() {
        Subscription current = subscription;
        if (current != null) {
            current.cancel();
        }
    }
}
