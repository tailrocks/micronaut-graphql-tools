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
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The deadline of one call. A call without a deadline never reaches this class, so it pays for neither a timer nor a thread.
 *
 * <p>The timer is the one of {@link CompletableFuture#orTimeout}: a token future per call, which the JDK removes from its timer queue as
 * soon as the token completes, so a call that ends early leaves nothing behind. The thread of the JDK timer, which is shared by the whole JVM, only marks the call. The
 * cancel of the HTTP exchange, which is the transport's code, and the failure of the call are one task of {@link #EXPIRY}, so that neither the
 * transport, nor the continuations and the observers of the client, ever run on the timer, and a blocking one delays no other deadline. Each expiry that finds no idle thread starts one, and an idle thread ends
 * after a few seconds, so no thread waits for a deadline and the pool has no size to configure.</p>
 */
@Internal
final class Deadlines {

    /** The threads that complete the calls that timed out; a continuation of such a call runs on one of them. */
    static final String THREAD_PREFIX = "graphql-client-deadline-";

    /** Runs the completion of the calls that timed out, one thread for each concurrent expiry. */
    static final Executor EXPIRY = expiryThreads();

    private static final long IDLE_SECONDS = 5;

    private Deadlines() {
    }

    /**
     * Converts a deadline to nanoseconds.
     *
     * @param timeout the deadline
     * @return the nanoseconds, never negative and at most {@link Long#MAX_VALUE}
     * @throws IllegalArgumentException when the deadline is zero or negative
     */
    static long nanos(Duration timeout) {
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("The timeout of a call must be positive, not " + timeout);
        }
        try {
            return timeout.toNanos();
        } catch (ArithmeticException tooLong) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Ends the call with a timeout when the deadline passes before the call is done: the HTTP exchange is cancelled and then the call is
     * failed on {@link #EXPIRY}. The timer ends with the call.
     *
     * @param call   the call to end
     * @param result the future that the caller holds, which tells that the call is done
     * @param nanos  the deadline, from now
     * @return the token of the deadline, which is done when the deadline passed or the call ended, for the specs
     */
    static CompletableFuture<Void> arm(Call<?> call, CompletableFuture<?> result, long nanos) {
        CompletableFuture<Void> token = new CompletableFuture<>();
        token.orTimeout(nanos, TimeUnit.NANOSECONDS);
        token.whenComplete((done, failure) -> {
            if (failure instanceof TimeoutException) {
                call.expire(timedOut(nanos), EXPIRY);
            }
        });
        result.whenComplete((value, failure) -> token.complete(null));
        return token;
    }

    private static GraphQLTransportException timedOut(long nanos) {
        String limit = Duration.ofNanos(nanos).toString();
        return new GraphQLTransportException("The call timed out: it did not finish within its deadline of " + limit,
                GraphQLTransportException.NO_STATUS, null, true, new TimeoutException("deadline of " + limit));
    }

    private static Executor expiryThreads() {
        AtomicInteger count = new AtomicInteger();
        ThreadFactory threads = task -> {
            Thread thread = new Thread(task, THREAD_PREFIX + count.incrementAndGet());
            thread.setDaemon(true);
            // not the class loader of the application that happened to expire the first call, which a thread of this pool would pin
            thread.setContextClassLoader(ClassLoader.getSystemClassLoader());
            return thread;
        };
        return new ThreadPoolExecutor(0, Integer.MAX_VALUE, IDLE_SECONDS, TimeUnit.SECONDS, new SynchronousQueue<>(), threads);
    }
}
