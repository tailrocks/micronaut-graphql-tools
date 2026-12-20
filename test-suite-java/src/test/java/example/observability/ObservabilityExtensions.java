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
package example.observability;

import graphql.ExecutionResult;
import graphql.GraphQLContext;
import io.micrometer.core.instrument.Tag;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.execution.GraphQLRequestObserver;
import io.micronaut.graphql.tools.micrometer.GraphQLMeterTags;
import io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The extension points of the request observer, the meter tags and the request span: application beans that use only public types. */
public final class ObservabilityExtensions {

    // The environment that turns these beans on, next to the observability fixtures
    public static final String EXTENSIONS = "observability-extensions";

    private ObservabilityExtensions() {
    }

    // tag::observer[]
    @Singleton
    @Requires(env = EXTENSIONS)
    public static class RecordedRequests implements GraphQLRequestObserver {

        private final List<String> events = new CopyOnWriteArrayList<>();

        @Override
        public Object start(GraphQLContext context) {
            events.add("start");
            return "token";
        }

        @Override
        public void operationStarted(Object token, GraphQLContext context, @Nullable String operationName, String operationType) {
            events.add("operationStarted " + token + " " + operationName + " " + operationType);
        }

        @Override
        public void dispatched(Object token) {
            events.add("dispatched " + token);
        }

        @Override
        public void end(Object token, @Nullable String operationName, @Nullable String operationType,
                        @Nullable ExecutionResult result, @Nullable Throwable failure, GraphQLContext context) {
            events.add("end " + token + " " + operationName + " " + operationType + " errors=" + (result == null ? 0 : result.getErrors().size()));
        }

        public List<String> events() {
            return events;
        }
    }
    // end::observer[]

    // tag::meter-tags[]
    @Singleton
    @Requires(env = EXTENSIONS)
    public static class OperationTypeTag implements GraphQLMeterTags {

        @Override
        public Iterable<Tag> tags(@Nullable String operationName, @Nullable String operationType,
                                  @Nullable ExecutionResult result, GraphQLContext context) {
            return List.of(Tag.of("type", operationType == null ? "none" : operationType));
        }
    }
    // end::meter-tags[]

    // tag::span-attributes[]
    @Singleton
    @Requires(env = EXTENSIONS)
    public static class ErrorCountAttribute implements AttributesExtractor<GraphQLServerRequest, ExecutionResult> {

        @Override
        public void onStart(AttributesBuilder attributes, Context parentContext, GraphQLServerRequest request) {
        }

        @Override
        public void onEnd(AttributesBuilder attributes, Context context, GraphQLServerRequest request,
                          @Nullable ExecutionResult result, @Nullable Throwable error) {
            if (result != null) {
                attributes.put(AttributeKey.longKey("app.graphql.errors"), (long) result.getErrors().size());
            }
        }
    }
    // end::span-attributes[]

    // tag::span-name-extractor[]
    @Singleton
    @Requires(env = EXTENSIONS)
    public static class SpanNameWithType implements SpanNameExtractor<GraphQLServerRequest> {

        @Override
        public String extract(GraphQLServerRequest request) {
            String name = request.getOperationName() != null ? request.getOperationName() : "anonymous";
            return "graphql " + request.getOperationType() + " " + name;
        }
    }
    // end::span-name-extractor[]

}
