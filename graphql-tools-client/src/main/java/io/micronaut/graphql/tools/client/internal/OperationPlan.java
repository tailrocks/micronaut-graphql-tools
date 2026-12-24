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

import io.micronaut.aop.InterceptedMethod;
import io.micronaut.aop.MethodInvocationContext;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.bind.annotation.Bindable;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.naming.NameUtils;
import io.micronaut.core.reflect.ReflectionUtils;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.annotation.GraphQLOperation;
import io.micronaut.graphql.tools.client.annotation.GraphQLVariable;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.graphql.tools.client.observer.GraphQLClientObserver;
import io.micronaut.graphql.tools.client.internal.ws.DefaultGraphQLWebSocketClient;
import io.micronaut.graphql.tools.client.internal.ws.SubscriptionTransports;
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec;
import io.micronaut.graphql.tools.client.internal.serde.OperationRequest;
import io.micronaut.http.HttpMethod;
import io.micronaut.http.MutableHttpRequest;
import io.micronaut.http.annotation.CookieValue;
import io.micronaut.http.annotation.Header;
import io.micronaut.http.client.HttpClientRegistry;
import io.micronaut.http.cookie.Cookie;
import io.micronaut.inject.ExecutableMethod;
import org.reactivestreams.Publisher;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Everything that a call of one operation method needs, worked out once from the compile-time metadata and the signature of the
 * method: the document, how each parameter binds (a variable, a header or a cookie), what the result is and how it is returned.
 * A call only picks the values of its parameters.
 */
@Internal
final class OperationPlan {

    /**
     * The plan of a method that is not an operation, which goes on to the Micronaut HTTP client advice.
     */
    static final OperationPlan NOT_AN_OPERATION = new OperationPlan();

    private static final String CONTINUATION = "kotlin.coroutines.Continuation";
    private static final String UNIT = "kotlin.Unit";
    private static final Set<String> STREAMS = Set.of("org.reactivestreams.Publisher", "reactor.core.publisher.Flux",
            "kotlinx.coroutines.flow.Flow");
    private static final Argument<Object> DYNAMIC = Argument.OBJECT_ARGUMENT;
    private static final int[] NONE = new int[0];

    /**
     * How a method returns its result.
     */
    enum Shape {
        /** The result is the return value, so the call blocks. */
        SYNC,
        /** The result is a {@link CompletableFuture} or {@link java.util.concurrent.CompletionStage}. */
        FUTURE,
        /** The result is a {@link org.reactivestreams.Publisher} or a type that the conversion service builds from one. */
        PUBLISHER,
        /** The result is the value of a Kotlin {@code suspend} function. */
        SUSPEND,
        /** The result is a Kotlin {@code suspend} function handled by Micronaut Retryable. */
        SUSPEND_RETRY,
        /** The operation is a subscription, and the result is a stream with a connection for each subscription of it. */
        SUBSCRIPTION
    }

    private final Shape shape;
    private final DefaultGraphQLHttpClient client;
    @Nullable
    private final DefaultGraphQLWebSocketClient socket;
    private final String document;
    @Nullable
    private final String operationName;
    private final OperationType operationType;
    private final HttpMethod httpMethod;
    private final boolean unwrap;
    private final long timeoutNanos;
    private final Outcome outcome;
    private final Argument<?> responseType;
    private final String[] variableNames;
    private final Argument<?>[] variableTypes;
    private final int[] variableArguments;
    private final boolean identity;
    private final String[] staticHeaderNames;
    private final String[] staticHeaderValues;
    private final String[] headerNames;
    private final int[] headerArguments;
    // for each header, the arguments that replace it when they have a value: those of the header parameters of the same name
    private final int[][] staticHeaderReplacements;
    private final int[][] headerReplacements;
    private final String[] cookieNames;
    private final int[] cookieArguments;
    private final ConversionService conversionService;

    private OperationPlan() {
        this.shape = Shape.SYNC;
        this.client = null;
        this.socket = null;
        this.document = "";
        this.operationName = null;
        this.operationType = OperationType.QUERY;
        this.httpMethod = HttpMethod.POST;
        this.unwrap = false;
        this.timeoutNanos = 0;
        this.outcome = Outcome.RESPONSE;
        this.responseType = DYNAMIC;
        this.variableNames = new String[0];
        this.variableTypes = new Argument<?>[0];
        this.variableArguments = new int[0];
        this.identity = false;
        this.staticHeaderNames = new String[0];
        this.staticHeaderValues = new String[0];
        this.headerNames = new String[0];
        this.headerArguments = new int[0];
        this.staticHeaderReplacements = new int[0][];
        this.headerReplacements = new int[0][];
        this.cookieNames = new String[0];
        this.cookieArguments = new int[0];
        this.conversionService = null;
    }

    private OperationPlan(MethodInvocationContext<Object, Object> context, DefaultGraphQLHttpClient client, GraphQLCodec codec,
                          ConversionService conversionService, String document,
                          @Nullable SubscriptionTransports transports) {
        ExecutableMethod<Object, Object> method = context.getExecutableMethod();
        AnnotationMetadata metadata = context.getAnnotationMetadata();
        String member = method.getDeclaringType().getName() + "#" + method.getMethodName();
        this.client = client;
        this.conversionService = conversionService;
        this.document = document;
        this.operationName = metadata.stringValue(GraphQLOperationMetadata.class, "operationName").filter(name -> !name.isEmpty()).orElse(null);
        this.operationType = OperationType.valueOf(metadata.stringValue(GraphQLOperationMetadata.class, "operationType").orElse("query")
                .toUpperCase(java.util.Locale.ROOT));
        this.unwrap = "field".equals(metadata.stringValue(GraphQLOperationMetadata.class, "payload").orElse("data"));
        boolean get = metadata.enumValue(GraphQLOperation.class, "method", GraphQLOperation.Method.class).orElse(GraphQLOperation.Method.POST)
                == GraphQLOperation.Method.GET;
        if (get && operationType != OperationType.QUERY) {
            throw new IllegalStateException("Only a query can be sent with GET, not a " + operationType + ", in " + member);
        }
        this.httpMethod = get ? HttpMethod.GET : HttpMethod.POST;
        this.timeoutNanos = timeoutNanos(metadata, member, operationType, conversionService);

        String[] declared = metadata.stringValues(GraphQLOperationMetadata.class, "variables");
        Argument<?>[] arguments = method.getArguments();
        int count = method.isSuspend() ? arguments.length - 1 : arguments.length;
        int[] declaredArguments = new int[declared.length];
        Arrays.fill(declaredArguments, -1);
        List<String> headers = new ArrayList<>();
        List<Integer> headerArgs = new ArrayList<>();
        List<String> cookies = new ArrayList<>();
        List<Integer> cookieArgs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Argument<?> argument = arguments[i];
            AnnotationMetadata parameter = argument.getAnnotationMetadata();
            if (parameter.hasAnnotation(Header.class)) {
                headers.add(parameter.stringValue(Header.class).filter(name -> !name.isEmpty()).or(() -> parameter.stringValue(Header.class, "name").filter(name -> !name.isEmpty())).orElseGet(() -> NameUtils.hyphenate(argument.getName())));
                headerArgs.add(i);
            } else if (parameter.hasAnnotation(CookieValue.class)) {
                cookies.add(parameter.stringValue(CookieValue.class).filter(name -> !name.isEmpty()).orElse(argument.getName()));
                cookieArgs.add(i);
            } else if (parameter.hasStereotype(Bindable.class)) {
                throw unsupported(member, "the parameter " + argument.getName() + " is bound by an HTTP annotation; an operation method takes variables, "
                        + "@Header and @CookieValue parameters only");
            } else {
                String name = parameter.stringValue(GraphQLVariable.class).filter(value -> !value.isEmpty()).orElse(argument.getName());
                int index = Arrays.asList(declared).indexOf(name);
                if (index < 0) {
                    throw unsupported(member, "the parameter " + argument.getName() + " binds the variable $" + name + ", which the operation does not declare "
                            + "(it declares " + Arrays.toString(declared) + "); name the variable with @GraphQLVariable, or mark the parameter "
                            + "@Header or @CookieValue");
                }
                if (declaredArguments[index] >= 0) {
                    throw unsupported(member, "the parameters " + arguments[declaredArguments[index]].getName() + " and " + argument.getName()
                            + " both bind the variable $" + name);
                }
                declaredArguments[index] = i;
            }
        }
        int bound = (int) Arrays.stream(declaredArguments).filter(index -> index >= 0).count();
        this.variableNames = new String[bound];
        this.variableTypes = new Argument<?>[bound];
        this.variableArguments = new int[bound];
        int at = 0;
        for (int i = 0; i < declared.length; i++) {
            if (declaredArguments[i] >= 0) {
                variableNames[at] = declared[i];
                variableTypes[at] = boxed(arguments[declaredArguments[i]]);
                variableArguments[at++] = declaredArguments[i];
            }
        }
        this.identity = bound == arguments.length && isSequence(variableArguments);
        this.headerNames = headers.toArray(new String[0]);
        this.headerArguments = headerArgs.stream().mapToInt(Integer::intValue).toArray();
        this.cookieNames = cookies.toArray(new String[0]);
        this.cookieArguments = cookieArgs.stream().mapToInt(Integer::intValue).toArray();
        List<String> staticNames = new ArrayList<>();
        List<String> staticValues = new ArrayList<>();
        for (AnnotationValue<Header> header : metadata.getAnnotationValuesByType(Header.class)) {
            String name = header.stringValue("name").orElse("");
            String value = header.stringValue().orElse("");
            // the metadata lists the method first, then the interface, then those that it extends: the first value of a name counts
            if (!name.isEmpty() && !value.isEmpty() && staticNames.stream().noneMatch(name::equalsIgnoreCase)) {
                staticNames.add(name);
                staticValues.add(value);
            }
        }
        this.staticHeaderNames = staticNames.toArray(new String[0]);
        this.staticHeaderValues = staticValues.toArray(new String[0]);
        this.staticHeaderReplacements = new int[staticHeaderNames.length][];
        for (int i = 0; i < staticHeaderNames.length; i++) {
            staticHeaderReplacements[i] = parametersNamed(staticHeaderNames[i], 0);
        }
        this.headerReplacements = new int[headerNames.length][];
        for (int i = 0; i < headerNames.length; i++) {
            headerReplacements[i] = parametersNamed(headerNames[i], i + 1);
        }

        InterceptedMethod intercepted = InterceptedMethod.of(context, conversionService);
        Argument<?> result;
        switch (intercepted.resultType()) {
            case SYNCHRONOUS -> {
                this.shape = Shape.SYNC;
                result = method.getReturnType().asArgument();
            }
            case COMPLETION_STAGE -> {
                if (method.isSuspend()) {
                    this.shape = metadata.findAnnotation("io.micronaut.retry.annotation.Retryable").isPresent()
                            ? Shape.SUSPEND_RETRY : Shape.SUSPEND;
                } else if (method.getReturnType().getType().isAssignableFrom(CompletableFuture.class)) {
                    this.shape = Shape.FUTURE;
                } else {
                    throw unsupported(member, "the return type " + method.getReturnType().getType().getName() + " is a CompletionStage that is not a "
                            + "CompletableFuture; return CompletableFuture or CompletionStage");
                }
                result = intercepted.returnTypeValue();
            }
            default -> {
                this.shape = Shape.PUBLISHER;
                result = intercepted.returnTypeValue();
            }
        }
        Class<?> returned = method.getReturnType().getType();
        if (operationType == OperationType.SUBSCRIPTION) {
            if (this.shape != Shape.PUBLISHER || !STREAMS.contains(returned.getName())) {
                throw unsupported(member, "the operation is a subscription, so the method returns a stream of its results: "
                        + "org.reactivestreams.Publisher, reactor.core.publisher.Flux or kotlinx.coroutines.flow.Flow, not "
                        + returned.getName());
            }
            if (transports == null) {
                throw unsupported(member, "the operation is a subscription, which needs the Micronaut WebSocket client "
                        + "(io.micronaut:micronaut-websocket) and the Netty HTTP client on the class path");
            }
            this.socket = transports.create(metadata);
        } else {
            this.socket = null;
        }
        Class<?> type = result.getType();
        Argument<?> dataType;
        if (type == GraphQLResponse.class) {
            this.outcome = Outcome.RESPONSE;
            dataType = result.getFirstTypeVariable().orElse(DYNAMIC);
        } else if (type == void.class || type == Void.class || UNIT.equals(type.getName())) {
            if (operationType == OperationType.SUBSCRIPTION) {
                throw unsupported(member, "a subscription method returns a stream of its payload or of GraphQLResponse, not of nothing");
            }
            this.outcome = Outcome.NOTHING;
            dataType = DYNAMIC;
        } else {
            this.outcome = Outcome.DATA;
            dataType = boxed(result);
        }
        this.responseType = codec.responseType(dataType, unwrap);
    }

    static OperationPlan of(MethodInvocationContext<Object, Object> context, HttpClientRegistry<?> registry, ServiceEndpoints endpoints,
                            GraphQLCodec codec, ConversionService conversionService, GraphQLClientObserver[] observers,
                            @Nullable SubscriptionTransports transports) {
        AnnotationMetadata metadata = context.getAnnotationMetadata();
        if (!metadata.hasAnnotation(GraphQLOperation.class)) {
            return NOT_AN_OPERATION;
        }
        ExecutableMethod<Object, Object> method = context.getExecutableMethod();
        String document = metadata.stringValue(GraphQLOperationMetadata.class, "document").orElse(null);
        if (document == null || document.isEmpty()) {
            throw new GraphQLClientException(GraphQLClientException.MISSING_OPERATION, method.getDeclaringType().getName() + "#" + method.getMethodName()
                    + " is annotated with @GraphQLOperation and has no compiled operation. Apply the annotation processor "
                    + "io.micronaut.graphql.tools:micronaut-graphql-tools-processor to the module that declares the client (annotationProcessor, ksp or kapt), "
                    + "and make sure that it ran on this interface. An operation that a client inherits from another interface is not compiled for it: "
                    + "declare it on the client interface itself.");
        }
        DefaultGraphQLHttpClient client = GraphQLHttpClientFactory.create(registry.getClient(endpoints.transportMetadata(metadata)), codec,
                endpoints.httpPath(metadata), endpoints.serverPath(metadata), CookieJar.Limits.DEFAULT, observers, null, Map.of(), Clock.systemUTC(),
                endpoints.failOnErrorStatus(metadata), null);
        return new OperationPlan(context, client, codec, conversionService, document, transports);
    }

    Shape shape() {
        return operationType == OperationType.SUBSCRIPTION ? Shape.SUBSCRIPTION : shape;
    }

    /**
     * @param values the values of the parameters of the call
     * @return the stream of the subscription, which opens its connection when it is subscribed to
     */
    Publisher<Object> subscribe(Object[] values) {
        return socket.subscribeOperation(request(values), null, customizer(values), unwrap, outcome);
    }

    <R> CompletableFuture<R> send(Object[] values) {
        return client.executeOperation(request(values), customizer(values), unwrap, outcome, timeoutNanos);
    }

    <R> R blocking(Object[] values) {
        return client.executeOperationBlocking(request(values), customizer(values), unwrap, outcome, timeoutNanos);
    }

    private OperationRequest request(Object[] values) {
        Object[] variables = values;
        if (!identity) {
            variables = new Object[variableArguments.length];
            for (int i = 0; i < variables.length; i++) {
                variables[i] = values[variableArguments[i]];
            }
        }
        return new OperationRequest(document, operationName, operationType, httpMethod, variableNames, variableTypes, variables, responseType);
    }

    @Nullable
    private Consumer<MutableHttpRequest<?>> customizer(Object[] values) {
        if (staticHeaderNames.length == 0 && headerNames.length == 0 && cookieNames.length == 0) {
            return null;
        }
        return http -> {
            for (int i = 0; i < staticHeaderNames.length; i++) {
                if (!anyValue(values, staticHeaderReplacements[i])) {
                    http.header(staticHeaderNames[i], staticHeaderValues[i]);
                }
            }
            for (int i = 0; i < headerNames.length; i++) {
                Object value = values[headerArguments[i]];
                if (value != null && !anyValue(values, headerReplacements[i])) {
                    http.header(headerNames[i], text(value));
                }
            }
            for (int i = 0; i < cookieNames.length; i++) {
                Object value = values[cookieArguments[i]];
                if (value != null) {
                    http.cookie(Cookie.of(cookieNames[i], text(value)));
                }
            }
        };
    }

    // the arguments of the header parameters of a name, compared without case, from the header parameter at an index on
    private int[] parametersNamed(String name, int from) {
        int[] found = NONE;
        for (int i = from; i < headerNames.length; i++) {
            if (headerNames[i].equalsIgnoreCase(name)) {
                found = Arrays.copyOf(found, found.length + 1);
                found[found.length - 1] = headerArguments[i];
            }
        }
        return found;
    }

    private static boolean anyValue(Object[] values, int[] arguments) {
        for (int argument : arguments) {
            if (values[argument] != null) {
                return true;
            }
        }
        return false;
    }

    private String text(Object value) {
        return value instanceof CharSequence ? value.toString() : conversionService.convert(value, String.class).orElseGet(value::toString);
    }

    /**
     * Reads {@link GraphQLOperation#timeout()}, which Micronaut has already resolved when it is a property placeholder.
     *
     * @return the deadline in nanoseconds, or {@code 0} for none
     */
    private static long timeoutNanos(AnnotationMetadata metadata, String member, OperationType type, ConversionService conversionService) {
        String text = metadata.stringValue(GraphQLOperation.class, "timeout").map(String::trim).orElse("");
        if (text.isEmpty()) {
            return 0;
        }
        if (type == OperationType.SUBSCRIPTION) {
            throw unsupported(member, "the operation is a subscription, which has no deadline: it is a stream with no end of its own. Remove the timeout; "
                    + "the connection acknowledgement timeout bounds the handshake, and the subscriber ends the stream");
        }
        Duration timeout = conversionService.convert(text, Duration.class).orElseThrow(() -> unsupported(member,
                "the timeout \"" + text + "\" is not a duration; write it as 5s, 500ms or PT5S"));
        if (timeout.isZero() || timeout.isNegative()) {
            throw unsupported(member, "the timeout " + text + " must be positive");
        }
        return Deadlines.nanos(timeout);
    }

    private static boolean isSequence(int[] indexes) {
        for (int i = 0; i < indexes.length; i++) {
            if (indexes[i] != i) {
                return false;
            }
        }
        return true;
    }

    private static Argument<?> boxed(Argument<?> argument) {
        return argument.getType().isPrimitive()
                ? Argument.of(ReflectionUtils.getWrapperType(argument.getType()), argument.getName(), argument.getAnnotationMetadata())
                : argument;
    }

    private static GraphQLClientException unsupported(String member, String reason) {
        return new GraphQLClientException(GraphQLClientException.UNSUPPORTED_SIGNATURE, member + ": " + reason);
    }
}
