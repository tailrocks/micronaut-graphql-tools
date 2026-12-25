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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.client.GraphQLClientAttributes;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.tracing.opentelemetry.instrument.http.client.MicronautHttpClientTelemetryFactory;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import jakarta.inject.Singleton;

import java.util.Locale;

/** Adds GraphQL operation metadata to the span created by Micronaut Tracing's outbound HTTP instrumenter. */
@Internal
@Singleton
@MicronautHttpClientTelemetryFactory.Client
@Requires(classes = {OpenTelemetry.class, AttributesExtractor.class, MicronautHttpClientTelemetryFactory.class,
        GraphQLClientAttributes.class})
@Requires(beans = OpenTelemetry.class)
@Requires(property = "micronaut.otel.enabled", notEquals = StringUtils.FALSE)
@Requires(property = GraphQLTracingConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class ClientSpanAttributesExtractor implements AttributesExtractor<MutableHttpRequest<?>, HttpResponse<?>> {

    private static final AttributeKey<String> OPERATION_NAME = AttributeKey.stringKey("graphql.operation.name");
    private static final AttributeKey<String> OPERATION_TYPE = AttributeKey.stringKey("graphql.operation.type");

    @Override
    public void onStart(AttributesBuilder attributes, Context parentContext, MutableHttpRequest<?> request) {
        request.getAttribute(GraphQLClientAttributes.OPERATION_NAME, String.class)
                .ifPresent(name -> attributes.put(OPERATION_NAME, OperationNameLimit.cut(name)));
        request.getAttribute(GraphQLClientAttributes.OPERATION_TYPE, OperationType.class)
                .ifPresent(type -> attributes.put(OPERATION_TYPE, type.name().toLowerCase(Locale.ROOT)));
    }

    @Override
    public void onEnd(AttributesBuilder attributes, Context context, MutableHttpRequest<?> request,
                      @Nullable HttpResponse<?> response, @Nullable Throwable error) {
    }
}
