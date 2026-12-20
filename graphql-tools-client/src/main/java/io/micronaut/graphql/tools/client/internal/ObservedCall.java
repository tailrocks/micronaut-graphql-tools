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
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpResponse;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A call with observers. The source future has no dependents; its terminal state is committed before observer notification, and
 * the public future is completed only after that notification returns. The one exception is an end that arrives while another
 * thread reports the response to the observers: it does not wait for that thread, so the public future may complete before the
 * end is reported, which the reporting thread then does.
 *
 * @param <R> the type of the result
 */
@Internal
final class ObservedCall<R> extends Call<R> {

    private final ClientCallObservation observation;
    private final ResultFuture resultFuture = new ResultFuture();
    private final Object publicationMonitor = new Object();
    private boolean publicationReady;
    private Replacement<R> replacement;

    ObservedCall(GraphQLCodec codec, Argument<?> responseType, boolean unwrap, boolean failOnErrorStatus, Outcome outcome,
                 @Nullable Consumer<HttpHeaders> responseHeadersObserver, GraphQLClientObserver[] observers,
                 @Nullable String operationName, @Nullable OperationType operationType) {
        this(codec, responseType, unwrap, failOnErrorStatus, outcome, responseHeadersObserver,
                ClientCallObservation.start(observers, operationName, operationType));
    }

    private ObservedCall(GraphQLCodec codec, Argument<?> responseType, boolean unwrap, boolean failOnErrorStatus, Outcome outcome,
                         @Nullable Consumer<HttpHeaders> responseHeadersObserver, ClientCallObservation observation) {
        super(codec, responseType, unwrap, failOnErrorStatus, outcome, responseHeadersObserver);
        this.observation = observation;
    }

    @Override
    void observe(HttpResponse<?> response) {
        observation.responseReceived(response.code(), response.getHeaders());
        super.observe(response);
    }

    @Override
    CompletableFuture<R> resultFuture() {
        return resultFuture;
    }

    @Override
    boolean completeResponse(R result, GraphQLClientOutcome requestOutcome) {
        return completeSourceValue(result, requestOutcome);
    }

    @Override
    public boolean complete(R result) {
        return completeSourceValue(result, GraphQLClientOutcome.ERROR);
    }

    @Override
    public boolean completeExceptionally(Throwable failure) {
        return completeSourceFailure(Objects.requireNonNull(failure, "failure"));
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        if (resultFuture.isDone()) {
            boolean cancelled = resultFuture.isCancelled();
            if (cancelled) {
                cancelSubscription();
            }
            return cancelled;
        }
        CancellationException cancellation = new CancellationException();
        boolean accepted = super.completeExceptionally(cancellation);
        if (accepted) {
            try {
                publish(null, cancellation, GraphQLClientOutcome.ERROR);
            } finally {
                cancelSubscription();
            }
            return true;
        }
        boolean cancelled = resultFuture.isDone() ? resultFuture.isCancelled() : isCancelled();
        if (cancelled) {
            cancelSubscription();
        }
        return cancelled;
    }

    private boolean completeSourceValue(R result, GraphQLClientOutcome outcome) {
        if (!super.complete(result)) {
            return false;
        }
        publish(result, null, outcome);
        return true;
    }

    private boolean completeSourceFailure(Throwable failure) {
        if (!super.completeExceptionally(failure)) {
            return false;
        }
        publish(null, failure, GraphQLClientOutcome.ERROR);
        return true;
    }

    private void publish(@Nullable R value, @Nullable Throwable failure, GraphQLClientOutcome outcome) {
        try {
            observation.end(outcome);
        } finally {
            Replacement<R> pending;
            synchronized (publicationMonitor) {
                publicationReady = true;
                pending = replacement;
                replacement = null;
            }
            if (pending == null) {
                publishResult(value, failure);
            } else {
                publishResult(pending.value(), pending.failure(), pending.exceptional());
            }
        }
    }

    private void applyObtrudedValue(R value) {
        if (super.complete(value)) {
            publish(value, null, GraphQLClientOutcome.ERROR);
            return;
        }
        queueOrApplyReplacement(new Replacement<>(value, null, false));
    }

    private void applyObtrudedException(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        if (super.completeExceptionally(failure)) {
            publish(null, failure, GraphQLClientOutcome.ERROR);
            return;
        }
        queueOrApplyReplacement(new Replacement<>(null, failure, true));
    }

    private void queueOrApplyReplacement(Replacement<R> next) {
        synchronized (publicationMonitor) {
            if (!publicationReady) {
                replacement = next;
                return;
            }
        }
        resultFuture.applyObtrusion(next.value(), next.failure(), next.exceptional());
    }

    private void publishResult(@Nullable R value, @Nullable Throwable failure) {
        if (failure == null) {
            resultFuture.publishValue(value);
        } else {
            resultFuture.publishFailure(failure);
        }
    }

    private void publishResult(@Nullable R value, @Nullable Throwable failure, boolean exceptional) {
        if (exceptional) {
            resultFuture.publishFailure(Objects.requireNonNull(failure, "failure"));
        } else {
            resultFuture.publishValue(value);
        }
    }

    private record Replacement<T>(@Nullable T value, @Nullable Throwable failure, boolean exceptional) {
    }

    private final class ResultFuture extends CompletableFuture<R> {

        @Override
        public boolean complete(R value) {
            return ObservedCall.this.complete(value);
        }

        @Override
        public boolean completeExceptionally(Throwable failure) {
            return ObservedCall.this.completeExceptionally(failure);
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return ObservedCall.this.cancel(mayInterruptIfRunning);
        }

        @Override
        public CompletableFuture<R> completeAsync(Supplier<? extends R> supplier) {
            return completeAsync(supplier, defaultExecutor());
        }

        @Override
        public CompletableFuture<R> completeAsync(Supplier<? extends R> supplier, Executor executor) {
            Objects.requireNonNull(supplier, "supplier");
            Objects.requireNonNull(executor, "executor");
            executor.execute(() -> {
                if (ObservedCall.this.isDone()) {
                    return;
                }
                R value;
                try {
                    value = supplier.get();
                } catch (Throwable failure) {
                    completeExceptionally(failure instanceof CompletionException ? failure : new CompletionException(failure));
                    return;
                }
                complete(value);
            });
            return this;
        }

        @Override
        public void obtrudeValue(R value) {
            ObservedCall.this.applyObtrudedValue(value);
        }

        @Override
        public void obtrudeException(Throwable failure) {
            ObservedCall.this.applyObtrudedException(failure);
        }

        private void publishValue(@Nullable R value) {
            super.complete(value);
        }

        private void publishFailure(Throwable failure) {
            super.completeExceptionally(failure);
        }

        private void applyObtrusion(@Nullable R value, @Nullable Throwable failure, boolean exceptional) {
            if (exceptional) {
                super.obtrudeException(Objects.requireNonNull(failure, "failure"));
            } else {
                super.obtrudeValue(value);
            }
        }
    }
}
