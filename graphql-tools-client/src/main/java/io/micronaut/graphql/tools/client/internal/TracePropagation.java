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
import io.micronaut.http.MutableHttpRequest;

import java.util.function.Consumer;

/**
 * Creates the step of a client from the builder that propagates the trace context or the baggage of the caller. OpenTelemetry is an
 * optional library of the application: this class names none of its types and loads {@link OpenTelemetryInjector}, the one class that
 * uses it, only when a setting is on, so that a client without a propagation setting never loads a class of OpenTelemetry. It looks up no
 * class by name, which would be reflection that a native image has to register: it uses the injector and treats the
 * {@link LinkageError} of a missing class as the answer.
 */
@Internal
final class TracePropagation {

    private TracePropagation() {
    }

    /**
     * Creates the step for a client.
     *
     * @param traceContext whether to send {@code traceparent} and {@code tracestate}
     * @param baggage      whether to send {@code baggage}
     * @return the step, or {@code null} when neither is asked for
     * @throws IllegalStateException when one is asked for and the OpenTelemetry API is missing or incompatible
     */
    static @Nullable Consumer<MutableHttpRequest<?>> create(boolean traceContext, boolean baggage) {
        if (!traceContext && !baggage) {
            return null;
        }
        try {
            return OpenTelemetryInjector.of(traceContext, baggage);
        } catch (LinkageError missing) {
            String setting = traceContext && baggage ? "propagateTraceContext(true) and propagateBaggage(true)"
                    : traceContext ? "propagateTraceContext(true)" : "propagateBaggage(true)";
            throw new IllegalStateException("The builder setting " + setting + " needs the OpenTelemetry API, which is missing or incompatible: "
                    + "add a compatible io.opentelemetry:opentelemetry-api to the application, or leave the setting off", missing);
        }
    }
}
