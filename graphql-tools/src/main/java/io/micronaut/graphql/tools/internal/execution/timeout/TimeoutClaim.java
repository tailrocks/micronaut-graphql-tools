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
package io.micronaut.graphql.tools.internal.execution.timeout;

import graphql.ExecutionResult;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * The outcome of one operation, decided once: the result of the execution or the timeout claims it first, and the
 * other does nothing. It also decides who ends the request observers, once: the timeout, at the time it answers, or the
 * execution. An operation without a timeout has no claim, so none of this costs it anything.
 */
@Internal
public final class TimeoutClaim {

    /**
     * The context key under which the document guard finds the claim of an operation with a response timeout. Not the class,
     * under which the request observers take the claim and delete it before the document is resolved.
     */
    public static final Object SELECTION = new Object();

    private static final int RUNNING = 0;
    private static final int COMPLETED = 1;
    private static final int TIMED_OUT = 2;

    private final AtomicInteger outcome = new AtomicInteger(RUNNING);

    private Consumer<ExecutionResult> observers;
    private ExecutionResult answer;
    private boolean started;
    private boolean reported;
    private volatile CompletableFuture<?> goingOn;
    private volatile boolean query;
    private volatile boolean selected;

    /**
     * Records what the selected operation of the resolved document is.
     *
     * @param mutation whether it is a mutation
     */
    public void selected(boolean mutation) {
        this.query = !mutation;
        this.selected = true;
    }

    /**
     * @return whether the operation may be a mutation: it is one, or no document was resolved yet
     */
    public boolean mayBeMutation() {
        return !query;
    }

    /**
     * @return whether the resolved document has said that the operation is a mutation
     */
    public boolean knownMutation() {
        return selected && !query;
    }

    /**
     * @return whether the operation went on as a possible mutation and is a query: it has to be cancelled after all
     */
    public boolean lateQuery() {
        return query && goingOn != null;
    }

    /**
     * Records an execution that goes on after its client got the timeout answer.
     *
     * @param execution the execution of graphql-java
     */
    public void goesOn(CompletableFuture<?> execution) {
        this.goingOn = execution;
    }

    /**
     * @return the execution that goes on after its client was answered, or null when none does
     */
    public @Nullable CompletableFuture<?> goingOn() {
        return goingOn;
    }

    /**
     * @return true when the normal completion owns the outcome, which stays true for later calls of the same owner
     */
    public boolean completes() {
        return outcome.compareAndSet(RUNNING, COMPLETED) || outcome.get() == COMPLETED;
    }

    /**
     * @return true for the one call that claims the timeout, false when the operation completed first or the timeout was claimed already
     */
    public boolean timesOut() {
        return outcome.compareAndSet(RUNNING, TIMED_OUT);
    }

    /**
     * @return whether the timeout owns the outcome
     */
    public boolean isTimedOut() {
        return outcome.get() == TIMED_OUT;
    }

    /**
     * @return false when the timeout owns the outcome, so that the execution starts no observer
     */
    public synchronized boolean starts() {
        started = !isTimedOut();
        return started;
    }

    /**
     * @param end ends the observers of the request with the answer of the timeout; it runs now when that answer exists already
     */
    public void observedBy(Consumer<ExecutionResult> end) {
        ExecutionResult late;
        synchronized (this) {
            observers = end;
            late = answer;
        }
        if (late != null) {
            answeredByTimeout(late);
        }
    }

    /**
     * @param result the answer of the timeout, which ends the observers that have started and have not ended
     * @return true when the execution started no observer and will start none: the caller observes the request as one that
     * was never reached
     */
    public boolean answeredByTimeout(ExecutionResult result) {
        Consumer<ExecutionResult> end;
        synchronized (this) {
            answer = result;
            if (!started) {
                return claimReport(false);
            }
            end = claimReport(true) ? observers : null;
        }
        if (end != null) {
            end.accept(result);
        }
        return false;
    }

    /**
     * @return true when the execution ends the observers of its request: the timeout does not own the outcome
     */
    public synchronized boolean reportsExecution() {
        return !isTimedOut() && claimReport(false);
    }

    private synchronized boolean claimReport(boolean timeout) {
        if (reported || timeout && observers == null) {
            return false;
        }
        reported = true;
        return true;
    }
}
