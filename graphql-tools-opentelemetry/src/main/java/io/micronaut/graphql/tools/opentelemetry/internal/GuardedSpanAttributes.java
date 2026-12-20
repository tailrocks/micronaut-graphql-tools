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
package io.micronaut.graphql.tools.opentelemetry.internal;

import graphql.ExecutionResult;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.internal.observer.FailureLog;
import io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;

/**
 * An application {@code AttributesExtractor} that cannot break the request span. The {@code Instrumenter} does not catch what an
 * extractor throws: an exception in {@code onStart} would leave the request without a span, and one in {@code onEnd} would
 * leave the span open and never exported. Here the exception is logged and the extractor skipped for that call, so the span
 * always starts and ends with the attributes that were set until then.
 */
@Internal
final class GuardedSpanAttributes implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {

    private final AttributesExtractor<GraphQLServerRequest, ExecutionResult> delegate;
    private final FailureLog failures;
    private final String name;

    GuardedSpanAttributes(AttributesExtractor<GraphQLServerRequest, ExecutionResult> delegate, FailureLog failures) {
        this.delegate = delegate;
        this.failures = failures;
        this.name = delegate.getClass().getName();
    }

    @Override
    public void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
        try {
            delegate.onStart(attributes, parentContext, request);
        } catch (Throwable e) {
            failures.warn(name + " onStart", "The attributes extractor " + name + " threw in onStart; the span starts without its other attributes", e);
        }
    }

    @Override
    public void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request, @Nullable ExecutionResult result,
                      @Nullable Throwable error) {
        try {
            delegate.onEnd(attributes, context, request, result, error);
        } catch (Throwable e) {
            failures.warn(name + " onEnd", "The attributes extractor " + name + " threw in onEnd; the span ends without its other attributes", e);
        }
    }

}
