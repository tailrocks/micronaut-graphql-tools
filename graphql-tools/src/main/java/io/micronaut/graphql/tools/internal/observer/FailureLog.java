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
package io.micronaut.graphql.tools.internal.observer;

import io.micronaut.core.annotation.Internal;
import org.slf4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Logs the failures of application extension points (observers, tag contributors, extractors) that the library isolates from
 * the request. A component that fails on every request would otherwise write a stack trace for every request: the first
 * failure of each key logs at warn level with its stack trace, and each later one logs a one-line warning without it.
 * One instance belongs to one bean, so the set of keys is as small as the set of failing components.
 */
@Internal
public final class FailureLog {

    private final Logger log;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    /**
     * @param log the logger of the bean that isolates the failures
     */
    public FailureLog(Logger log) {
        this.log = log;
    }

    /**
     * @param key     what fails, for example the class name of the component and the step; the stack trace is logged once for each key
     * @param message what happened and what the request keeps, without the failure
     * @param failure the failure
     */
    public void warn(String key, String message, Throwable failure) {
        if (reported.add(key)) {
            log.warn("{} (the stack trace is logged for the first failure only)", message, failure);
        } else {
            log.warn("{}: {}", message, failure.toString());
        }
    }

    /**
     * Logs a misbehavior that has no exception, such as a null result: a warning for the first one of each key, then debug level.
     *
     * @param key     what misbehaves, for example the class name of the component and the step
     * @param message what happened and what the request keeps
     */
    public void warn(String key, String message) {
        if (reported.add(key)) {
            log.warn("{} (logged for the first time only)", message);
        } else {
            log.debug(message);
        }
    }

}
