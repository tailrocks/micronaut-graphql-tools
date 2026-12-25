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

import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.internal.observer.BatchObserver;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import jakarta.inject.Singleton;

import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * Starts a span named after the loader for each batch, a child of the span that is current when the batch runs (the request
 * span). The span is current, on the thread and in the propagated context, while the batch function runs, and ends when its
 * result is ready. A failure is recorded on the span, without the {@code CompletionException} wrapper of an asynchronous stage, and passed on unchanged.
 */
@Internal
@Singleton
@Requires(classes = {OpenTelemetry.class, Tracer.class, BatchObserver.class})
@Requires(beans = OpenTelemetry.class)
@Requires(property = "micronaut.otel.enabled", notEquals = StringUtils.FALSE)
@Requires(property = GraphQLTracingConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class BatchSpanObserver implements BatchObserver {

    private final Tracer tracer;

    BatchSpanObserver(OpenTelemetry openTelemetry) {
        this.tracer = openTelemetry.getTracer(RequestSpanObserver.INSTRUMENTATION_NAME);
    }

    @Override
    public Handle forLoader(String loader) {
        return new Traced(tracer, loader);
    }

    private record Traced(Tracer tracer, String loader) implements Handle {

        @Override
        public <T> CompletionStage<T> observe(Supplier<CompletionStage<T>> batch) {
            Span span = tracer.spanBuilder(loader).setParent(Context.current()).startSpan();
            PropagatedContext inside = PropagatedContext.getOrEmpty().plus(new SpanPropagatedContext(Context.current().with(span)));
            CompletionStage<T> stage;
            try (PropagatedContext.Scope ignored = inside.propagate()) {
                stage = batch.get();
            } catch (RuntimeException | Error e) {
                fail(span, e);
                span.end();
                throw e;
            }
            return stage.whenComplete((value, failure) -> {
                if (failure != null) {
                    fail(span, failure);
                }
                span.end();
            });
        }

        private static void fail(Span span, Throwable failure) {
            span.recordException(unwrap(failure));
            span.setStatus(StatusCode.ERROR);
        }

        private static Throwable unwrap(Throwable failure) {
            Throwable result = failure;
            while (result instanceof CompletionException && result.getCause() != null) {
                result = result.getCause();
            }
            return result;
        }
    }

}
