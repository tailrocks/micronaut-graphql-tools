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
package io.micronaut.graphql.tools.tck;

import java.time.Duration;

/**
 * Waits for a value that another thread or the server produces, with a bounded timeout. A check that has no condition
 * to wait on (nothing should happen) does not use it.
 */
final class Await {

    private static final long POLL_MILLIS = 20;

    private Await() {
    }

    /** Reads the current value, for example a counter of the application under test. */
    @FunctionalInterface
    interface Probe<T, E extends Exception> {
        T read() throws E;
    }

    /**
     * Reads the probe until it returns the expected value.
     *
     * @param what    names the value in the failure message
     * @param timeout the longest wait; the probe is read once more after it
     * @throws AssertionError when the probe has not returned the expected value after the timeout
     */
    static <T, E extends Exception> void until(T expected, Probe<T, E> probe, Duration timeout, String what)
            throws E, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        T actual = probe.read();
        while (!expected.equals(actual)) {
            if (System.nanoTime() - deadline >= 0) {
                throw new AssertionError("expected <" + expected + "> but was <" + actual + "> after waiting "
                        + timeout.toMillis() + " ms: " + what);
            }
            Thread.sleep(POLL_MILLIS);
            actual = probe.read();
        }
    }
}
