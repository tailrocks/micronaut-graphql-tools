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
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.internal.observer.FailureLog;
import io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Creates the {@link Instrumenter} of the request span from the application's {@link OpenTelemetry} bean, the way the HTTP
 * integration of Micronaut Tracing creates its instrumenters. The {@code AttributesExtractor} beans of the application for
 * {@link GraphQLServerRequest} run after the built-in one, each behind a {@link GuardedSpanAttributes}: an extractor that throws is
 * logged and skipped, and the span still starts, ends and is exported.
 */
@Internal
@Factory
@Requires(classes = {OpenTelemetry.class, Instrumenter.class, ExecutionResult.class})
@Requires(beans = OpenTelemetry.class)
@Requires(property = "micronaut.otel.enabled", notEquals = StringUtils.FALSE)
@Requires(property = GraphQLTracingConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class RequestSpanInstrumenterFactory {

    private static final Logger LOG = LoggerFactory.getLogger(RequestSpanInstrumenterFactory.class);

    @Bean
    @Singleton
    Instrumenter<GraphQLServerRequest, ExecutionResult> requestInstrumenter(
            OpenTelemetry openTelemetry, List<AttributesExtractor<GraphQLServerRequest, ExecutionResult>> extractors) {
        FailureLog failures = new FailureLog(LOG);
        List<AttributesExtractor<GraphQLServerRequest, ExecutionResult>> guarded = extractors.stream()
                .<AttributesExtractor<GraphQLServerRequest, ExecutionResult>>map(extractor -> new GuardedSpanAttributes(extractor, failures))
                .toList();
        return Instrumenter.<GraphQLServerRequest, ExecutionResult>builder(openTelemetry, RequestSpanObserver.INSTRUMENTATION_NAME,
                        request -> RequestSpanObserver.FALLBACK_NAME)
                .addAttributesExtractor(new OperationSpanAttributes())
                .addAttributesExtractors(guarded)
                .setSpanStatusExtractor(new RequestSpanStatus())
                .buildInstrumenter(SpanKindExtractor.alwaysInternal());
    }

}
