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
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.observer.GraphQLClientOutcome;
import io.micronaut.http.HttpHeaders;

import java.util.Objects;

/**
 * The per-call tokens of the observers, and the order of their calls: start, then responseReceived at most once, then end once. The
 * state, guarded by the monitor that is never held while an observer runs, tells the phases apart: open, reporting the response,
 * reported, ended. An {@code end} that arrives from another thread while the response is being reported is recorded and delivered by
 * the reporting thread as soon as the observers return, so it never overtakes {@code responseReceived} and never waits for it. The
 * monitor orders the three methods of one call: they never overlap, and each happens before the next, whichever thread calls it.
 */
@Internal
final class ClientCallObservation {

    private static final Object FAILED_START = new Object();

    private final GraphQLClientObserver[] observers;
    private final Object[] tokens;
    private final @Nullable String operationName;
    private final OperationType operationType;
    private State state = State.OPEN;
    private @Nullable GraphQLClientOutcome pendingEnd;

    private ClientCallObservation(GraphQLClientObserver[] observers, Object[] tokens, @Nullable String operationName,
                                 OperationType operationType) {
        this.observers = observers;
        this.tokens = tokens;
        this.operationName = operationName;
        this.operationType = operationType;
    }

    static ClientCallObservation start(GraphQLClientObserver[] observers, @Nullable String operationName,
                                       @Nullable OperationType operationType) {
        if (observers.length == 0) {
            throw new IllegalArgumentException("At least one observer is required");
        }
        OperationType requiredType = Objects.requireNonNull(operationType, "operationType");
        Object[] tokens = new Object[observers.length];
        for (int i = 0; i < observers.length; i++) {
            try {
                tokens[i] = Objects.requireNonNull(observers[i].start(operationName, requiredType), "observer token");
            } catch (RuntimeException failure) {
                tokens[i] = FAILED_START;
                log("A GraphQL client request observer failed to start", failure);
            }
        }
        return new ClientCallObservation(observers, tokens, operationName, requiredType);
    }

    void responseReceived(int status, HttpHeaders headers) {
        synchronized (this) {
            if (state != State.OPEN) {
                return;
            }
            state = State.REPORTING;
        }
        try {
            for (int i = 0; i < observers.length; i++) {
                if (tokens[i] == FAILED_START) {
                    continue;
                }
                try {
                    observers[i].responseReceived(tokens[i], status, headers);
                } catch (RuntimeException failure) {
                    log("A GraphQL client request observer failed to read a response", failure);
                }
            }
        } finally {
            GraphQLClientOutcome deferred;
            synchronized (this) {
                deferred = pendingEnd;
                pendingEnd = null;
                state = deferred == null ? State.REPORTED : State.ENDED;
            }
            if (deferred != null) {
                notifyObservers(deferred);
            }
        }
    }

    void end(GraphQLClientOutcome outcome) {
        synchronized (this) {
            if (state == State.ENDED) {
                return;
            }
            if (state == State.REPORTING) {
                if (pendingEnd == null) {
                    pendingEnd = outcome;
                }
                return;
            }
            state = State.ENDED;
        }
        notifyObservers(outcome);
    }

    private void notifyObservers(GraphQLClientOutcome outcome) {
        for (int i = 0; i < observers.length; i++) {
            if (tokens[i] == FAILED_START) {
                continue;
            }
            try {
                observers[i].end(tokens[i], operationName, operationType, outcome);
            } catch (RuntimeException failure) {
                log("A GraphQL client request observer failed to finish", failure);
            }
        }
    }

    private enum State {
        /** No response was reported and the call has not ended. */
        OPEN,
        /** The observers are reading the response; an end is deferred until they return. */
        REPORTING,
        /** The response was reported once and the call has not ended; a second response is not reported. */
        REPORTED,
        /** The end was claimed; nothing else is reported. */
        ENDED
    }

    private static void log(String message, RuntimeException failure) {
        ObserverLogger.LOG.log(System.Logger.Level.WARNING, message, failure);
    }

    private static final class ObserverLogger {

        private static final System.Logger LOG = System.getLogger(ClientCallObservation.class.getName());
    }
}
