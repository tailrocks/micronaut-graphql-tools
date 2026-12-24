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
package io.micronaut.graphql.tools.internal.protection;

import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import io.micronaut.core.annotation.Internal;
import org.slf4j.Logger;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Logs the failures of one limit's measurement at WARN, at most once a minute, so that a client cannot flood the log. The line
 * has the name of the operation and the class of the exception, not its message, which can carry values of the request.
 * The clock is {@code System.nanoTime()}: the library injects none here.
 */
@Internal
final class MeasurementFailures {

    private static final long INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);
    private static final int MAX_NAME_LENGTH = 256;

    private final AtomicLong nextLine = new AtomicLong(System.nanoTime());

    void warn(Logger log, InstrumentationExecuteOperationParameters parameters, String limit, RuntimeException e, String outcome) {
        long now = System.nanoTime();
        long next = nextLine.get();
        if (now - next < 0 || !nextLine.compareAndSet(next, now + INTERVAL_NANOS)) {
            return;
        }
        String name = parameters.getExecutionContext().getOperationDefinition().getName();
        log.warn("GraphQL operation {} could not be measured against the {} limit ({}), so {}. Further failures are not logged for a minute",
                shown(name), limit, e.getClass().getName(), outcome);
    }

    /**
     * @param name the name of an operation, or null for an anonymous one
     * @return the name as a log line shows it, cut when it is long
     */
    static String shown(String name) {
        if (name == null) {
            return "<anonymous>";
        }
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }
}
