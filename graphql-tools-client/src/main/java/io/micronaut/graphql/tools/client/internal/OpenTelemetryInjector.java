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
import io.micronaut.http.MutableHttpRequest;
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;

import java.util.function.Consumer;

/**
 * Writes the W3C trace context, the baggage, or both of the current OpenTelemetry context into a request. The propagators are fixed, not
 * those that the application configured, so that what leaves the process is what the builder setting says and nothing more: a
 * configured propagator list that includes baggage cannot send baggage through {@code propagateTraceContext}. It runs on the thread
 * that makes the call, so {@link Context#current()} is the context of the caller. This is the only class of the module that uses
 * OpenTelemetry, and only {@link TracePropagation} loads it.
 */
@Internal
final class OpenTelemetryInjector implements Consumer<MutableHttpRequest<?>> {

    private static final TextMapSetter<MutableHttpRequest<?>> HEADERS = (request, name, value) -> {
        if (request != null) {
            request.getHeaders().set(name, value);
        }
    };

    private final TextMapPropagator propagator;

    private OpenTelemetryInjector(TextMapPropagator propagator) {
        this.propagator = propagator;
    }

    static OpenTelemetryInjector of(boolean traceContext, boolean baggage) {
        TextMapPropagator trace = W3CTraceContextPropagator.getInstance();
        TextMapPropagator bag = W3CBaggagePropagator.getInstance();
        return new OpenTelemetryInjector(traceContext && baggage ? TextMapPropagator.composite(trace, bag) : traceContext ? trace : bag);
    }

    @Override
    public void accept(MutableHttpRequest<?> request) {
        propagator.inject(Context.current(), request, HEADERS);
    }
}
