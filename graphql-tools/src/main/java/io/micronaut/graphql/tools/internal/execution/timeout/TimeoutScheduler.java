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

import io.micronaut.core.annotation.Internal;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The scheduler of the operation and field timeout timers. It is the library's own and removes a cancelled timer from its queue at
 * once ({@code removeOnCancelPolicy}), which the shared {@code scheduled} executor of Micronaut does not: an operation
 * that finishes in time cancels its timer, and a long timeout would otherwise keep every such timer queued until its
 * deadline. The timer thread only hands work off: the work of a timed-out operation goes to the executor of the
 * operations, and to the bounded pool of this class ({@link #blocking}: 2 to 64 daemon threads) when there is none or
 * the executor does not take it. The DataLoader dispatch fallback does not use that pool: its check, which can block on
 * a loader, runs on a second bounded pool ({@link #checks}: up to 16 daemon threads), so that blocked checks cannot take
 * the threads that the timeouts need. The class is deliberately not an executor type, so that no metrics binder wraps the
 * bean. The bean is always present and starts no thread until the first timer is scheduled, which happens only when an
 * execution timeout, a field timeout or the DataLoader dispatch fallback is configured; its threads are daemon threads that
 * end after a minute without work.
 */
@Internal
@Singleton
public class TimeoutScheduler {

    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
            runnable -> daemon(runnable, "graphql-tools-timeout"));

    private final ThreadPoolExecutor blocking = new ThreadPoolExecutor(2, 64, 1, TimeUnit.MINUTES, new SynchronousQueue<>(),
            runnable -> daemon(runnable, "graphql-tools-timeout-worker"));

    // ticks of many executions arrive faster than the threads take them, so they wait instead of skipping a period;
    // one execution has at most one check here
    private final ThreadPoolExecutor checks = new ThreadPoolExecutor(16, 16, 1, TimeUnit.MINUTES, new LinkedBlockingQueue<>(4096),
            runnable -> daemon(runnable, "graphql-tools-dispatch-fallback"));

    public TimeoutScheduler() {
        timer.setRemoveOnCancelPolicy(true);
        timer.setKeepAliveTime(1, TimeUnit.MINUTES);
        timer.allowCoreThreadTimeOut(true);
        blocking.allowCoreThreadTimeOut(true);
        checks.allowCoreThreadTimeOut(true);
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread thread = new Thread(runnable, name);
        thread.setDaemon(true);
        return thread;
    }

    /**
     * @param action the timeout of one operation, which runs on the timer thread and must only submit work
     * @param nanos  the timeout
     * @return the timer, which removes itself from the queue when cancelled
     */
    public ScheduledFuture<?> scheduleTimeout(Runnable action, long nanos) {
        return schedule(action, nanos, TimeUnit.NANOSECONDS);
    }

    /**
     * @param command the work to run
     * @param delay   the delay
     * @param unit    the unit of the delay
     * @return the timer
     */
    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        return timer.schedule(command, delay, unit);
    }

    /**
     * @param action     the dispatch fallback of one operation, which runs on the timer thread and must only submit work
     * @param delayNanos the delay of the first run
     * @param periodNanos the time from the end of a run to the next one
     * @return the timer, which removes itself from the queue when cancelled
     */
    public ScheduledFuture<?> scheduleRepeating(Runnable action, long delayNanos, long periodNanos) {
        return timer.scheduleWithFixedDelay(action, delayNanos, periodNanos, TimeUnit.NANOSECONDS);
    }

    /**
     * @return the queue of the pending timers
     */
    public BlockingQueue<Runnable> getQueue() {
        return timer.getQueue();
    }

    /**
     * @return the bounded pool for the work of a timed-out operation when the operations have no executor, or the
     *         executor does not take it; it rejects the work when its 64 threads are busy. The check of the dispatch
     *         fallback does not use it
     */
    public ExecutorService blocking() {
        return blocking;
    }

    /**
     * @return the bounded pool of the checks of the DataLoader dispatch fallback; a check waits in its queue when its 16
     *         threads are busy, and it rejects a check when 4096 wait, then the next tick of that execution tries again
     */
    public ExecutorService checks() {
        return checks;
    }

    /**
     * Stops the scheduler with the application context.
     */
    @PreDestroy
    void stop() {
        blocking.shutdownNow();
        checks.shutdownNow();
        timer.shutdownNow();
    }
}
