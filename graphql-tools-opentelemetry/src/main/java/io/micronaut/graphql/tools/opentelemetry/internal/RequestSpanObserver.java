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
import graphql.GraphQLContext;
import graphql.GraphQLError;
import graphql.execution.UnknownOperationException;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.core.util.StringUtils;
import io.micronaut.graphql.tools.execution.GraphQLRequestObserver;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import io.micronaut.graphql.tools.internal.observer.FailureLog;
import io.micronaut.graphql.tools.opentelemetry.GraphQLServerRequest;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletionException;

/**
 * Starts one span for each request with an OpenTelemetry {@link Instrumenter}, a child of the span that is current when the
 * execution begins (the HTTP server span, when the application has the HTTP integration of micronaut-tracing), and ends it
 * with the result. The span is named like the OpenTelemetry GraphQL semantic conventions say: the operation type, plus the
 * operation name when {@code micronaut.graphql.tools.tracing.add-operation-name-to-span-name} is true. It is current on the
 * thread that runs the operation and in the propagated context of the execution, so that a span started inside a resolver is
 * its child, and the spans of the selected fields are its children. A {@code SpanNameExtractor} bean for
 * {@link GraphQLServerRequest} names the span once the operation is known, in place of that rule; a bean that throws, or
 * returns null or a blank name, leaves the name of that rule, and the span, its scope and the spans of the fields are the same
 * as without the bean. An exception is logged with its stack trace once for each extractor class, then in one line; a null
 * or blank name is logged at warn level once, then at debug level.
 */
@Internal
@Singleton
@Requires(classes = {OpenTelemetry.class, Instrumenter.class, GraphQLRequestObserver.class})
@Requires(beans = OpenTelemetry.class)
@Requires(property = "micronaut.otel.enabled", notEquals = StringUtils.FALSE)
@Requires(property = GraphQLTracingConfiguration.PREFIX + ".enabled", notEquals = StringUtils.FALSE)
final class RequestSpanObserver implements GraphQLRequestObserver {

    static final String INSTRUMENTATION_NAME = "io.micronaut.graphql.tools";
    static final String CONTEXT_KEY = INSTRUMENTATION_NAME + ".request-span-context";
    static final String FALLBACK_NAME = "GraphQL Operation";

    private static final Logger LOG = LoggerFactory.getLogger(RequestSpanObserver.class);

    private static final AttributeKey<String> EXCEPTION_TYPE = AttributeKey.stringKey("exception.type");
    private static final AttributeKey<String> EXCEPTION_MESSAGE = AttributeKey.stringKey("exception.message");

    private final Instrumenter<GraphQLServerRequest, ExecutionResult> instrumenter;
    private final boolean addOperationName;
    @Nullable
    private final SpanNameExtractor<GraphQLServerRequest> names;
    private final FailureLog failures = new FailureLog(LOG);

    RequestSpanObserver(Instrumenter<GraphQLServerRequest, ExecutionResult> instrumenter, GraphQLTracingConfiguration configuration,
                        @Nullable SpanNameExtractor<GraphQLServerRequest> names) {
        this.addOperationName = configuration.isAddOperationNameToSpanName();
        this.instrumenter = instrumenter;
        this.names = names;
    }

    @Override
    public Object start(GraphQLContext context) {
        OperationRequest request = new OperationRequest(context);
        Context parent = Context.current();
        if (!instrumenter.shouldStart(parent, request)) {
            return new RequestSpan(request, null);
        }
        Context started = instrumenter.start(parent, request);
        context.put(CONTEXT_KEY, started);
        return new RequestSpan(request, started);
    }

    @Override
    public void operationStarted(Object token, GraphQLContext context, @Nullable String operationName, String operationType) {
        RequestSpan span = (RequestSpan) token;
        if (span.context == null) {
            return;
        }
        String name = OperationNameLimit.cut(operationName);
        span.request.operation(name, operationType);
        Span.fromContext(span.context).updateName(spanName(span.request, name, operationType));
        SpanPropagatedContext element = new SpanPropagatedContext(span.context);
        ExecutionState state = ExecutionState.of(context);
        PropagatedContext propagated = state != null ? state.addToPropagatedContext(element)
                : PropagatedContext.getOrEmpty().plus(element);
        span.opener = Thread.currentThread();
        span.scope = propagated.propagate();
    }

    /** The name of the {@code SpanNameExtractor} bean, or the default one when there is no bean or its name is unusable. */
    private String spanName(OperationRequest request, @Nullable String operationName, String operationType) {
        if (names != null) {
            String extractor = names.getClass().getName();
            try {
                String name = names.extract(request);
                if (name != null && !name.isBlank()) {
                    return name;
                }
                failures.warn(extractor, "The span name extractor " + extractor + " returned a blank name; the span keeps its default name");
            } catch (Throwable e) {
                failures.warn(extractor, "The span name extractor " + extractor + " threw; the span keeps its default name", e);
            }
        }
        return addOperationName && operationName != null ? operationType + " " + operationName : operationType;
    }

    @Override
    public void dispatched(Object token) {
        closeScope((RequestSpan) token);
    }

    /**
     * Closes the scope on the thread that opened it; a fast asynchronous result can end the request on another one. An
     * {@code Error} leaves graphql-java without {@link #dispatched}, and the end of the request, on that thread, closes it then.
     */
    private static void closeScope(RequestSpan span) {
        PropagatedContext.Scope scope = span.scope;
        if (scope != null && span.opener == Thread.currentThread()) {
            span.scope = null;
            scope.close();
        }
    }

    @Override
    public void end(Object token, @Nullable String operationName, @Nullable String operationType, @Nullable ExecutionResult result,
                    @Nullable Throwable failure, GraphQLContext context) {
        RequestSpan span = (RequestSpan) token;
        if (span.context == null) {
            return;
        }
        closeScope(span);
        String name = OperationNameLimit.cut(operationName);
        span.request.operation(name, operationType);
        if (result != null && !result.getErrors().isEmpty()) {
            Span current = Span.fromContext(span.context);
            for (GraphQLError error : result.getErrors()) {
                current.addEvent("exception", Attributes.of(EXCEPTION_TYPE, String.valueOf(error.getErrorType()),
                        EXCEPTION_MESSAGE, message(error.getMessage(), operationName, name)));
            }
        }
        instrumenter.end(span.context, span.request, result, recorded(failure, operationName, name));
    }

    /** graphql-java puts the operation name of a request into some messages; a long one is cut there too. */
    private static String message(@Nullable String message, @Nullable String operationName, @Nullable String name) {
        String text = String.valueOf(message);
        return operationName == name ? text : text.replace(operationName, name);
    }

    /**
     * graphql-java puts the name that a request asked for into the message of this exception, and the span records the message
     * and the stack trace; so it is copied for a long name. Any other failure stays as it is, with its type and its cause.
     */
    @Nullable
    private static Throwable recorded(@Nullable Throwable failure, @Nullable String operationName, @Nullable String name) {
        if (operationName == name) {
            return failure;
        }
        Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
        if (!(cause instanceof UnknownOperationException) || cause.getMessage() == null) {
            return failure;
        }
        UnknownOperationException copy = new UnknownOperationException(cause.getMessage().replace(operationName, name));
        copy.setStackTrace(cause.getStackTrace());
        return copy;
    }

    /** The span of one request, and the scope that makes it current while the operation is dispatched. */
    private static final class RequestSpan {

        private final OperationRequest request;
        private final Context context;
        private PropagatedContext.Scope scope;
        private Thread opener;

        private RequestSpan(OperationRequest request, @Nullable Context context) {
            this.request = request;
            this.context = context;
        }
    }

}
