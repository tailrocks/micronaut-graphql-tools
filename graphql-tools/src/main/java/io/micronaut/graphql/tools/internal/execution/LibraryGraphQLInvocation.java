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
package io.micronaut.graphql.tools.internal.execution;

import io.micronaut.graphql.tools.internal.RequiresLibraryGraphQL;
import io.micronaut.graphql.tools.internal.input.LenientVariables;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.ExecutionResultImpl;
import graphql.GraphQL;
import graphql.GraphQLContext;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import io.micronaut.configuration.graphql.DefaultGraphQLExecutionInputCustomizer;
import io.micronaut.configuration.graphql.DefaultGraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer;
import io.micronaut.configuration.graphql.GraphQLInvocation;
import io.micronaut.configuration.graphql.GraphQLInvocationData;
import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.annotation.Secondary;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.convert.value.ConvertibleValues;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.http.multipart.CompletedPart;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.customizer.GraphQLErrorsCustomizer;
import io.micronaut.graphql.tools.internal.LibraryBeanSelection;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration.ExecutionConfiguration;
import io.micronaut.graphql.tools.execution.DataLoaderBatchStatistics;
import io.micronaut.graphql.tools.execution.GraphQLContextContributor;
import io.micronaut.graphql.tools.execution.GraphQLExecutionErrors;
import io.micronaut.graphql.tools.execution.GraphQLExecutionInputContributor;
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest;
import io.micronaut.graphql.tools.execution.GraphQLTransport;
import io.micronaut.graphql.tools.internal.error.OutputErrors;
import io.micronaut.graphql.tools.internal.exceptions.configuration.ExecutionSetupException;
import io.micronaut.graphql.tools.internal.execution.disconnect.DisconnectWatcher;
import io.micronaut.graphql.tools.internal.execution.persisted.PersistedQueries;
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutClaim;
import io.micronaut.graphql.tools.internal.execution.timeout.TimeoutScheduler;
import io.micronaut.graphql.tools.internal.http.ExtensionsInvocationData;
import io.micronaut.graphql.tools.internal.observer.ObserverInstrumentation;
import io.micronaut.graphql.tools.internal.protection.GetMutationGuard;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.executor.ExecutorConfiguration;
import io.micronaut.scheduling.executor.ExecutorSelector;
import jakarta.inject.Singleton;
import org.dataloader.DataLoaderRegistry;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.NonBlocking;
import reactor.util.context.ContextView;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;

/**
 * The library's {@link GraphQLInvocation}: it replaces the transport's default one, which runs parsing, validation and
 * every synchronous resolver on the thread that receives the request (the Netty event loop). An operation hops once to
 * the configured executor ({@code micronaut.graphql.tools.execution.executor}, {@code blocking} by default) before
 * graphql-java runs, so that parsing, validation and every synchronous resolver run there. Nothing starts before the
 * returned publisher is subscribed. The application's {@link GraphQLExecutionInputCustomizer} publisher is subscribed on
 * the subscribing thread with the subscriber's Reactor context, and cancelling the returned publisher cancels that
 * subscription. With {@code none} the operation runs on the caller thread. The library does not
 * hop again at the execution strategy or per field. An error of a value that an output type cannot write has a message of the
 * library when the result leaves the invocation; code inside graphql-java, such as the request observers, sees the original
 * ({@link OutputErrors}).
 *
 * <p>The order: build the base {@link ExecutionInput} with the {@link ExecutionState} in its GraphQL
 * context and, when the application has batch loader beans, the lazy {@link LazyDataLoaderRegistry}; call the
 * application's customizer (skipped when it is the transport's default); put the state back when the customizer built a
 * fresh input; call the {@code GraphQLContextContributor} beans; call the {@code GraphQLExecutionInputContributor} beans, which
 * return the input and keep the context and the registry of the execution; run graphql-java. The propagated context is captured once on the calling thread and
 * installed in the hop only when the executing thread does not hold it already.
 * An operation that the executor rejects never reaches graphql-java, so the invocation reports it to the request observers itself.
 * It is captured when {@link #execute} is called, not when the returned publisher is subscribed, so a subscriber on
 * another thread does not lose it.</p>
 *
 * <p>The bean is {@code @Secondary}: an application {@code GraphQLInvocation} of any kind (a bean without a qualifier,
 * a {@code @Primary} one, or one that declares {@code @Replaces(DefaultGraphQLInvocation.class)}) is the one an
 * unqualified injection point gets, and this bean stays registered beside it. It steps aside only when the
 * application declares a {@code DefaultGraphQLInvocation} bean through a factory, because it replaces that type.</p>
 */
@Internal
@Singleton
@Secondary
@Replaces(DefaultGraphQLInvocation.class)
@RequiresLibraryGraphQL
@Requires(condition = LibraryBeanSelection.NoApplicationDefaultInvocation.class)
public final class LibraryGraphQLInvocation implements GraphQLInvocation {

    /**
     * Key of the subscriber context of a WebSocket operation, under which its handler puts a {@code CompletableFuture<Void>}
     * that completes once nothing of the execution runs any more: it outlives an operation that was cancelled or timed out
     * while a resolver runs.
     */
    public static final String ENDS = "io.micronaut.graphql.tools.ends";

    private static final Logger LOG = LoggerFactory.getLogger(LibraryGraphQLInvocation.class);
    private static final String EXECUTOR_KEY = GraphQLToolsConfiguration.EXECUTION_EXECUTOR;
    /** The key of the Reactor context under which a caller of {@link #execute} with a holder passes it. */
    private static final Object OPERATION = new Object();

    private final boolean selected;
    private final GraphQL graphQL;
    private final @Nullable GraphQLExecutionInputCustomizer customizer;
    private final @Nullable DataLoaderTable loaders;
    private final DataLoaderTable table;
    private final GraphQLContextContributor @Nullable [] contributors;
    private final GraphQLExecutionInputContributor @Nullable [] inputContributors;
    private final @Nullable String customizerName;
    private final @Nullable ExecutorService executor;
    private final String executorName;
    private final GraphQLErrorsCustomizer @Nullable [] errorsCustomizers;
    /**
     * The pool that runs the errors customizers when the executor does not take them, or null when they stay on the thread
     * that has the result: there is no customizer, or no executor.
     */
    private final @Nullable ExecutorService customizerFallback;
    private final @Nullable DisconnectWatcher disconnectWatcher;
    private final @Nullable Duration timeout;
    private final @Nullable Duration responseTimeout;
    private final @Nullable TimeoutScheduler scheduler;
    /** The delay of the DataLoader dispatch fallback in nanoseconds, or 0 when it is off. */
    private final long fallbackDelayNanos;
    private final long fallbackPeriodNanos;
    private final boolean fallbackAfterResolvers;
    private final @Nullable HttpStatus timeoutStatus;
    private final @Nullable HttpStatus rejectedStatus;
    private final @Nullable PersistedQueries persisted;
    /** Null when there is no {@code GraphQLRequestObserver} bean. */
    private final @Nullable ObserverInstrumentation observers;

    LibraryGraphQLInvocation(GraphQL graphQL, GraphQLExecutionInputCustomizer customizer, GraphQLToolsConfiguration configuration,
                             ExecutorSelector executorSelector, BeanContext beanContext, DataLoaderTable loaders,
                             List<GraphQLContextContributor> contributors, List<GraphQLExecutionInputContributor> inputContributors,
                             List<GraphQLErrorsCustomizer> errorsCustomizers, @Nullable DisconnectWatcher disconnectWatcher,
                             @Nullable ObserverInstrumentation observers) {
        this.observers = observers;
        this.disconnectWatcher = configuration.getHttp().isCancelOnDisconnect() ? disconnectWatcher : null;
        this.errorsCustomizers = errorsCustomizers.isEmpty() ? null : errorsCustomizers.toArray(new GraphQLErrorsCustomizer[0]);
        PreparsedDocumentProvider current = graphQL.getPreparsedDocumentProvider();
        PreparsedDocumentProvider guarded = current instanceof GetMutationGuard ? current : new GetMutationGuard(current);
        // outside the guard, which checks the document that the delegate parsed or cached
        PreparsedDocumentProvider provider = configuration.getExecution().isLenientVariables()
                ? new LenientVariables(guarded, graphQL.getGraphQLSchema()) : guarded;
        this.graphQL = provider == current ? graphQL : graphQL.transform(changed -> changed.preparsedDocumentProvider(provider));
        this.customizer = customizer.getClass() == DefaultGraphQLExecutionInputCustomizer.class ? null : customizer;
        this.customizerName = this.customizer == null ? null : this.customizer.getClass().getName();
        // The setup that can fail on configuration (the registry bean, the executor, the timer) runs only when this bean
        // is the one that serves the transport. Beside an application invocation it is an unused member of a collection
        // of invocations, which must not fail, so it stays inert and fails fast if it is ever called.
        this.selected = ExecutionContextAvailability.isAvailable(beanContext);
        if (selected) {
            rejectRegistryBean(beanContext);
        }
        // no loader bean and no contributor, no registry: graphql-java keeps its empty registry and selects its no-op dispatch strategy
        this.loaders = loaders.isEmpty() ? null : loaders;
        this.table = loaders;
        this.contributors = contributors.isEmpty() ? null : contributors.toArray(new GraphQLContextContributor[0]);
        this.inputContributors = inputContributors.isEmpty() ? null : inputContributors.toArray(new GraphQLExecutionInputContributor[0]);
        this.executorName = configuration.getExecution().getExecutor();
        this.executor = selected ? resolveExecutor(executorName, executorSelector, beanContext) : null;
        this.timeout = selected ? configuration.getExecution().getTimeout() : null;
        Duration fallback = selected ? configuration.getExecution().getDataLoaderDispatchFallback() : null;
        Duration fallbackPeriod = configuration.getExecution().getDataLoaderDispatchFallbackPeriod();
        this.fallbackDelayNanos = fallback == null ? 0 : fallback.toNanos();
        this.fallbackPeriodNanos = fallback == null ? 0 : (fallbackPeriod == null ? fallback : fallbackPeriod).toNanos();
        this.fallbackAfterResolvers = configuration.getExecution().isDataLoaderDispatchFallbackAfterResolvers();
        this.responseTimeout = selected ? configuration.getExecution().getResponseTimeout() : null;
        this.scheduler = timeout == null && responseTimeout == null && fallback == null
                ? null : beanContext.getBean(TimeoutScheduler.class);
        this.customizerFallback = this.errorsCustomizers == null || executor == null ? null
                : beanContext.getBean(TimeoutScheduler.class).blocking();
        this.timeoutStatus = httpStatus(configuration.getHttp().getExecutionTimeoutStatus());
        this.rejectedStatus = httpStatus(configuration.getHttp().getExecutionRejectedStatus());
        // null for mode off, so that the request path pays one null check
        this.persisted = selected ? PersistedQueries.create(configuration, beanContext) : null;
    }

    private static @Nullable HttpStatus httpStatus(@Nullable Integer code) {
        return code == null ? null : HttpStatus.valueOf(code);
    }

    /**
     * @return the name of the executor that runs the operations, as configured
     */
    public String executorName() {
        return executorName;
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
        return execute(data, GraphQLTransport.HTTP, request, response, ConvertibleValues.empty());
    }

    /**
     * Runs one operation: the entry point of the transports. {@link #invoke} delegates to it for HTTP; the WebSocket
     * handler calls it with its own transport, the upgrade request, no response and the connection attributes.
     *
     * @param data       the query, operation name and variables, and the extensions when it is an {@link ExtensionsInvocationData}
     * @param transport  how the operation arrived
     * @param request    the HTTP request or the upgrade request, or null
     * @param response   the HTTP response, or null when the transport has none
     * @param attributes the connection attributes of a WebSocket connection, else empty
     * @return a publisher of the one result
     */
    public Publisher<ExecutionResult> execute(GraphQLInvocationData data, GraphQLTransport transport,
                                              @Nullable HttpRequest<?> request, @Nullable MutableHttpResponse<?> response,
                                              ConvertibleValues<Object> attributes) {
        if (!selected) {
            throw new IllegalStateException("The library's GraphQLInvocation is not the one that serves the transport: the application "
                    + "provides its own GraphQLInvocation, so this bean was not set up. Call the application's invocation instead.");
        }
        PropagatedContext captured = ExecutionState.withRequest(PropagatedContext.getOrEmpty(), transport, request);
        return Mono.deferContextual(context -> {
            ExecutionState state = new ExecutionState(captured, transport, request, response, attributes, executor, customizerName);
            // the holder travels in the subscriber's context, not in a captured variable: the HTTP path, which has none, allocates nothing for it
            AtomicReference<GraphQLExecutionRequest> holder = context.getOrDefault(OPERATION, null);
            if (holder != null) {
                holder.set(state);
            }
            if (disconnectWatcher != null && request != null && transport == GraphQLTransport.HTTP) {
                state.disconnectWatcher(disconnectWatcher);
            }
            CompletableFuture<Void> ended = transport == GraphQLTransport.WEBSOCKET ? context.getOrDefault(ENDS, null) : null;
            Execution execution = ended == null ? new Execution(data, state, timeout == null && responseTimeout == null ? null : new TimeoutClaim())
                    : new ReportedExecution(data, state, timeout == null && responseTimeout == null ? null : new TimeoutClaim(), ended);
            if (timeout != null) {
                ScheduledFuture<?> timer = scheduler.scheduleTimeout(execution::timeOut, timeout.toNanos());
                execution.whenOver(() -> timer.cancel(false));
            }
            if (customizer != null) {
                execution.startCustomized(context);
            } else if (executor == null) {
                execution.run();
            } else {
                try {
                    executor.execute(execution);
                } catch (RejectedExecutionException e) {
                    execution.reject(e, null);
                } catch (RuntimeException e) {
                    execution.completeExceptionally(e);
                }
            }
            Mono<ExecutionResult> outcome = Mono.fromFuture(execution);
            // with an executor the execution customizes its own result before it completes, see Execution.deliver
            return errorsCustomizers == null || customizerFallback != null ? outcome
                    : outcome.map(result -> customizeErrors(result, state, data));
        });
    }

    /**
     * As {@link #execute(GraphQLInvocationData, GraphQLTransport, HttpRequest, MutableHttpResponse, ConvertibleValues)}, for a
     * caller that customizes the errors of the events of a subscription.
     *
     * @param data       the query, operation name and variables, and the extensions when it is an {@link ExtensionsInvocationData}
     * @param transport  how the operation arrived
     * @param request    the HTTP request or the upgrade request, or null
     * @param response   the HTTP response, or null when the transport has none
     * @param attributes the connection attributes of a WebSocket connection, else empty
     * @param operation  receives the view of this operation when it is subscribed, before any result, for
     *                   {@link #customizeErrors(ExecutionResult, GraphQLExecutionRequest)}
     * @return a publisher of the one result
     */
    public Publisher<ExecutionResult> execute(GraphQLInvocationData data, GraphQLTransport transport,
                                              @Nullable HttpRequest<?> request, @Nullable MutableHttpResponse<?> response,
                                              ConvertibleValues<Object> attributes, AtomicReference<GraphQLExecutionRequest> operation) {
        return Mono.from(execute(data, transport, request, response, attributes)).contextWrite(context -> context.put(OPERATION, operation));
    }

    /**
     * The view of an operation that never ran, for the customizers of the error that rejected it: the same state an execution
     * has, with the execution input built from the request data, since none was.
     *
     * @param data       the query, operation name and variables, and the extensions when it is an {@link ExtensionsInvocationData}
     * @param transport  how the operation arrived
     * @param request    the HTTP request or the upgrade request, or null
     * @param attributes the connection attributes of a WebSocket connection, else empty
     * @return the view of the rejected operation
     */
    public GraphQLExecutionRequest rejected(GraphQLInvocationData data, GraphQLTransport transport, @Nullable HttpRequest<?> request,
                                            ConvertibleValues<Object> attributes) {
        PropagatedContext captured = ExecutionState.withRequest(PropagatedContext.getOrEmpty(), transport, request);
        ExecutionState state = new ExecutionState(captured, transport, request, null, attributes, executor, customizerName);
        state.executionInput(newInput(data).build());
        return state;
    }

    /**
     * @return the executor that runs the operations, or null when they run on the calling thread ({@code none})
     */
    public @Nullable Executor executor() {
        return executor;
    }

    /**
     * Applies the {@link GraphQLErrorsCustomizer} beans to one result; a subscription event is a response of its own.
     *
     * @param executionResult the result
     * @param request         the operation that the result belongs to, with its execution input
     * @return the result, with the customized errors when there are customizers and the result has errors
     */
    public ExecutionResult customizeErrors(ExecutionResult executionResult, GraphQLExecutionRequest request) {
        if (errorsCustomizers == null || !hasErrors(executionResult)) {
            return executionResult;
        }
        List<GraphQLError> errors = executionResult.getErrors();
        List<GraphQLError> current = errors;
        for (GraphQLErrorsCustomizer customizer : errorsCustomizers) {
            try {
                List<GraphQLError> customized = customizer.customize(current, request);
                if (customized == null) {
                    throw new IllegalStateException("returned null instead of a list of errors");
                }
                current = customized;
                if (current.isEmpty()) {
                    break;
                }
            } catch (RuntimeException e) {
                LOG.error("The GraphQLErrorsCustomizer {} failed; the errors are sent as the previous customizer left them",
                        customizer.getClass().getName(), e);
            }
        }
        return current == errors ? executionResult : ExecutionResultImpl.newExecutionResult().from(executionResult).errors(current).build();
    }

    /**
     * @return whether {@link #customizeErrorsWhereAllowed} must be called for the events of a subscription: there is a
     *         customizer and the operations have an executor
     */
    public boolean customizesAwayFromNonBlockingThreads() {
        return customizerFallback != null;
    }

    /**
     * As {@link #customizeErrors(ExecutionResult, GraphQLExecutionRequest)}, on a thread that may block: the calling one,
     * or, when the calling thread is {@link NonBlocking} and the operations have an executor, one of that executor.
     *
     * @param result  the result
     * @param request the operation that the result belongs to
     * @return the customized result
     */
    public Mono<ExecutionResult> customizeErrorsWhereAllowed(ExecutionResult result, GraphQLExecutionRequest request) {
        if (customizerFallback == null || !hasErrors(result) || !(Thread.currentThread() instanceof NonBlocking)) {
            return Mono.just(customizeErrors(result, request));
        }
        PropagatedContext context = PropagatedContext.getOrEmpty();
        return Mono.create(sink -> {
            AtomicBoolean cancelled = new AtomicBoolean();
            sink.onCancel(() -> cancelled.set(true));
            offLoad(() -> {
                if (cancelled.get()) { // while the call waited for a thread: nobody gets the result
                    return;
                }
                try (PropagatedContext.Scope ignored = context.propagate()) {
                    sink.success(customizeErrors(result, request));
                } catch (Throwable e) {
                    sink.error(e);
                }
            });
        });
    }

    /**
     * Runs the errors customizers away from the calling thread. When neither the executor of the operations nor the
     * fallback pool takes the task, it runs here: the client must get its answer, with the errors as the customizers
     * leave them.
     */
    private void offLoad(Runnable task) {
        if (!submit(task, customizerFallback)) {
            LOG.warn("No executor took the GraphQLErrorsCustomizer call, so it runs on the thread {}", Thread.currentThread().getName());
            task.run();
        }
    }

    /** Gives the task to the executor of the operations, else to the fallback; false when neither takes it. */
    private boolean submit(Runnable task, ExecutorService fallbackPool) {
        if (executor != null) {
            try {
                executor.execute(task);
                return true;
            } catch (RuntimeException e) {
                LOG.debug("The executor of the operations did not take a task: {}", e.toString());
            }
        }
        try {
            fallbackPool.execute(task);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * An operation that ended before its input was built (rejected, cancelled, timed out) has none yet, and the customizers
     * must still see its operation name and locale, so the input is built from the request data, once, and only for a result with errors.
     */
    private ExecutionResult customizeErrors(ExecutionResult executionResult, ExecutionState state, GraphQLInvocationData data) {
        if (state.lacksExecutionInput() && hasErrors(executionResult)) {
            state.executionInput(newInput(data).build());
        }
        return customizeErrors(executionResult, state);
    }

    private static boolean hasErrors(ExecutionResult executionResult) {
        List<GraphQLError> errors = executionResult.getErrors();
        return errors != null && !errors.isEmpty();
    }

    private static ExecutionInput.Builder newInput(GraphQLInvocationData data) {
        ExecutionInput.Builder builder = ExecutionInput.newExecutionInput()
                .query(data.getQuery())
                .operationName(data.getOperationName())
                .variables(data.getVariables());
        if (data instanceof ExtensionsInvocationData withExtensions) {
            builder.extensions(withExtensions.getExtensions());
        }
        return builder;
    }

    /**
     * @param name        the executor name from the configuration
     * @param selector    finds the executor
     * @param beanContext the bean context
     * @return the executor, or null for {@code none}; fails startup for a name that is unknown or reserved
     */
    public static ExecutorService resolveExecutor(String name, ExecutorSelector selector, BeanContext beanContext) {
        if (name.equals(ExecutionConfiguration.NO_EXECUTOR)) {
            return null;
        }
        if (name.equals(TaskExecutors.SCHEDULED)) {
            throw new ExecutionSetupException(BindingCode.UNKNOWN_EXECUTOR, EXECUTOR_KEY + " is 'scheduled', the executor of "
                    + "scheduled tasks, which does not run operations. Use 'blocking' (the default), 'io', 'virtual', "
                    + "an executor configured under " + ExecutorConfiguration.PREFIX + ", or 'none' to run on the calling thread.");
        }
        return selector.select(name).orElseThrow(() -> new ExecutionSetupException(BindingCode.UNKNOWN_EXECUTOR,
                unknownExecutor(EXECUTOR_KEY + " is '" + name + "'", name, beanContext,
                        "Use one of them, or 'none' to run on the calling thread, or configure '" + name + "' under " + ExecutorConfiguration.PREFIX + ".")));
    }

    /**
     * @param subject     what names the executor, for example the key with its value or an {@code @ExecuteOn} with its location
     * @param name        the executor name
     * @param beanContext the bean context
     * @param fix         the closing advice
     * @return the message of the failure, with the executor beans that exist
     */
    static String unknownExecutor(String subject, String name, BeanContext beanContext, String fix) {
        List<String> names = new ArrayList<>();
        beanContext.getBeanRegistrations(ExecutorService.class).forEach(registration -> names.add(registration.getIdentifier().getName()));
        names.sort(null);
        StringBuilder message = new StringBuilder(subject).append(", which names no executor bean. ");
        message.append("The executor beans are: ").append(String.join(", ", names)).append(". ").append(fix);
        return message.toString();
    }

    private static void rejectRegistryBean(BeanContext beanContext) {
        List<String> beans = new ArrayList<>();
        beanContext.getBeanDefinitions(DataLoaderRegistry.class).forEach(definition -> beans.add(definition.getDeclaringType().orElse(definition.getBeanType()).getName()));
        if (!beans.isEmpty()) {
            beans.sort(null);
            throw new ExecutionSetupException(BindingCode.DATA_LOADER_REGISTRY_BEAN, "The application has a DataLoaderRegistry bean ("
                    + String.join(", ", beans) + "). The library's invocation does not use it: its loaders would be shared across "
                    + "operations on one WebSocket connection. Fix: register the loaders as BatchLoader beans (BatchLoader, "
                    + "BatchLoaderWithContext, MappedBatchLoader or MappedBatchLoaderWithContext), add them in a "
                    + "GraphQLContextContributor through the registry of the ExecutionInput, or provide your own GraphQLInvocation "
                    + "with @Replaces(DefaultGraphQLInvocation.class).");
        }
    }

    /** Whether the variables hold an uploaded file; a loop, as a client decides how deep they are. */
    private static boolean holdsFile(Map<String, Object> variables) {
        Deque<Object> left = new ArrayDeque<>();
        left.push(variables);
        while (!left.isEmpty()) {
            Object value = left.pop();
            if (value instanceof CompletedPart) {
                return true;
            }
            Collection<?> children = value instanceof Map<?, ?> map ? map.values() : value instanceof List<?> list ? list : List.of();
            for (Object child : children) {
                if (child != null) {
                    left.push(child);
                }
            }
        }
        return false;
    }

    private static ExecutionResult contributorFailed() {
        return ExecutionResultImpl.newExecutionResult()
                .data(null)
                .addError(GraphqlErrorBuilder.newError()
                        .message("The operation could not be prepared: an internal error occurred.")
                        .extensions(Map.of("code", GraphQLExecutionErrors.INTERNAL_ERROR))
                        .build())
                .build();
    }

    private static ExecutionResult cancelled() {
        return ExecutionResultImpl.newExecutionResult()
                .data(null)
                .addError(GraphqlErrorBuilder.newError()
                        .message("The operation was cancelled before it started.")
                        .extensions(Map.of("code", GraphQLExecutionErrors.EXECUTION_CANCELLED))
                        .build())
                .build();
    }

    /**
     * The result of an operation-level failure: one error with the code, and no result of any field. When the failure has an
     * HTTP status and the response still has the status {@code 200}, the response takes the status and the result has no
     * {@code data} entry at all, because a response with a {@code data} entry, also {@code null}, is a response of an
     * execution that ran (GraphQL over HTTP asks a {@code 2xx} for it under {@code application/graphql-response+json}). Without
     * a status, with no response (a WebSocket operation) or with a status that something else set, the result is the one of
     * every release before the option: {@code data} of {@code null}.
     *
     * @param code     the {@code extensions.code} of the error
     * @param message  the message of the error
     * @param status   the configured status of this failure, or null
     * @param response the response of the HTTP request, or null
     * @return the result
     */
    private static ExecutionResult operationFailure(String code, String message, @Nullable HttpStatus status,
                                                    @Nullable MutableHttpResponse<?> response) {
        boolean answered = status != null && response != null && response.status() == HttpStatus.OK;
        if (answered) {
            response.status(status);
        }
        ExecutionResultImpl.Builder result = ExecutionResultImpl.newExecutionResult();
        if (!answered) {
            // a builder that never sets data has no data entry in the specification map
            result.data(null);
        }
        return result.addError(GraphqlErrorBuilder.newError().message(message).extensions(Map.of("code", code)).build()).build();
    }

    /**
     * One operation: the task of the hop, the receiver of graphql-java's result and the future of the result. Cancelling
     * the future, which the cancellation of the response subscription does, marks the execution cancelled.
     */
    private class Execution extends CompletableFuture<ExecutionResult> implements Runnable, BiConsumer<ExecutionResult, Throwable> {

        /** The request; a persisted-query request that names a stored text is replaced by one with that text, before the input is built. */
        private GraphQLInvocationData data;
        private final ExecutionState state;
        private volatile Disposable customizerSubscription;
        private final @Nullable TimeoutClaim claim;

        Execution(GraphQLInvocationData data, ExecutionState state, @Nullable TimeoutClaim claim) {
            this.data = data;
            this.state = state;
            this.claim = claim;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            // the subscriber cancels after it has the result too, and a result that is done has nothing left to stop
            boolean live = !isDone();
            if (live) {
                state.cancel();
                // a pending stage may never complete, so nothing else would stop the watch of the connection
                state.finished();
            }
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (live) {
                disposeCustomizer();
            }
            return cancelled;
        }

        /**
         * Disposes the customizer subscription if it is stored. The caller has already made this future done, and
         * {@link #startCustomized} checks that after it stores the subscription, so whichever of the two comes second
         * disposes it, and a customizer that never completes is not left subscribed.
         */
        private void disposeCustomizer() {
            Disposable subscription = customizerSubscription;
            if (subscription != null) {
                subscription.dispose();
            }
        }

        @Override
        public boolean complete(ExecutionResult result) {
            return (claim == null || claim.completes()) && deliver(result);
        }

        /**
         * Completes with the result. With an executor the errors customizers run first, here and not where the result is
         * subscribed to: an operation can be done before that, and the subscriber is often an event loop thread. A result
         * that such a thread completes is handed to the executor for the customizers.
         */
        private boolean deliver(ExecutionResult result) {
            if (customizerFallback == null || !hasErrors(result)) {
                return super.complete(result);
            }
            if (isDone()) {
                return false;
            }
            Runnable completion = () -> inContext(() -> completeCustomized(result));
            if (Thread.currentThread() instanceof NonBlocking) {
                offLoad(completion);
            } else {
                completion.run();
            }
            return true;
        }

        private void completeCustomized(ExecutionResult result) {
            // cancelled while it waited for its thread: there is no response, so no customizer runs
            if (isDone()) {
                return;
            }
            try {
                super.complete(customizeErrors(result, state, data));
            } catch (Throwable e) {
                super.completeExceptionally(e);
            }
        }

        @Override
        public boolean completeExceptionally(Throwable failure) {
            return (claim == null || claim.completes()) && super.completeExceptionally(failure);
        }

        /**
         * The timer of {@code execution.timeout} fired, on the timer thread, which only submits. The claim decides
         * once whether the timeout or the execution owns the outcome, and the loser does nothing. The winner of the
         * timeout submits two independent tasks, to the executor of the operations or to the bounded pool of the
         * scheduler: one completes the result, whose continuation is code of the application (errors customizers), and
         * one cancels the execution, which runs callbacks of the application. Neither waits for the other. When no
         * executor takes the completion, it runs on the timer thread, because the client must get its answer; a
         * cancellation that no executor takes is dropped. The cancelled flag is set before either task is submitted, as
         * it is one volatile write that runs no code of the application: whenever the client has its answer, a stage
         * that completes later aborts, so a later field never starts after the answer. Only the abort of the stages
         * that are still pending waits for the cancellation task.
         */
        void timeOut() {
            if (claim == null) {
                return;
            }
            if (!claim.timesOut()) {
                cancelWhatGoesOn();
                return;
            }
            state.markTimedOut();
            Runnable completion = () -> inContext(() -> answerTimeout("The operation did not finish within " + timeout + " and was cancelled."));
            // the cancellation task can run before the subscription is stored and before this future is done, so it may
            // have found nothing to dispose and startCustomized may have seen a future that was not done yet: a task that
            // a worker runs disposes after the completion. The timer thread never runs the callbacks of the application.
            Runnable disposingCompletion = () -> {
                completion.run();
                inContext(this::disposeCustomizer);
            };
            if (!dispatch(disposingCompletion)) {
                completion.run();
            }
            if (!dispatch(() -> inContext(this::cancelAfterTimeOut))) {
                LOG.warn("The cancellation of a timed-out operation was dropped, because no executor took it. Callbacks of the application that cancel the operation did not run.");
            }
        }

        /** {@code execution.timeout} also ends a mutation that went on after its client was answered. */
        private void cancelWhatGoesOn() {
            CompletableFuture<?> goingOn = claim.goingOn();
            if (goingOn == null || goingOn.isDone()) {
                return;
            }
            state.markTimedOut();
            if (!dispatch(() -> inContext(this::cancelAfterTimeOut))) {
                LOG.warn("The cancellation of a timed-out operation was dropped, because no executor took it. Callbacks of the application that cancel the operation did not run.");
            }
        }

        /** Runs the action when nothing of the operation is left: with its result, or when what went on after it ends. */
        void whenOver(Runnable action) {
            whenComplete((result, failure) -> {
                CompletableFuture<?> goingOn = claim == null ? null : claim.goingOn();
                if (goingOn == null) {
                    action.run();
                } else {
                    goingOn.whenComplete((late, lateFailure) -> action.run());
                }
            });
        }

        /** Whether the operation is answered and nothing of it goes on. */
        private boolean isOver() {
            if (!isDone()) {
                return false;
            }
            CompletableFuture<?> goingOn = claim == null ? null : claim.goingOn();
            return goingOn == null || goingOn.isDone();
        }

        private void answerTimeout(String message) {
            ExecutionResult result = operationFailure(GraphQLExecutionErrors.EXECUTION_TIMEOUT, message, timeoutStatus, state.response());
            endObservers(result);
            deliver(result);
        }

        /**
         * The timer of {@code execution.response-timeout} fired: the client is answered as for a timeout. A query is cancelled
         * with it; a mutation goes on, and no longer watches the connection, which is free to close after the answer.
         */
        private boolean answerTooLate(CompletableFuture<ExecutionResult> execution, boolean file) {
            // an answer releases the files of the request, which a mutation that goes on may still read
            if (claim == null) {
                return false;
            }
            if (file && claim.mayBeMutation()) {
                // while the document is not resolved it may be a query, which is limited: look again later, unless the other
                // timeout has answered meanwhile or nobody waits for the answer any more
                return !claim.knownMutation() && !claim.isTimedOut() && !state.isCancelled() && !execution.isDone();
            }
            if (!claim.timesOut()) {
                return false;
            }
            boolean mutation = claim.mayBeMutation();
            if (mutation) {
                // on the timer thread, before the handoff: execution.timeout may fire while the answer waits for a thread
                claim.goesOn(execution);
                // the guard may have resolved a query since: it did not see this execution going on
                if (claim.lateQuery()) {
                    state.markTimedOut();
                }
            } else {
                // before the handoff too: execution.timeout cannot cancel what this timer claimed
                state.markTimedOut();
            }
            Runnable answer = () -> inContext(() -> {
                String message = "The operation did not answer within " + responseTimeout;
                if (mutation) {
                    state.finished();
                    answerTimeout(message + " and goes on.");
                } else {
                    answerTimeout(message + " and was cancelled.");
                }
            });
            // on its own and first, as for execution.timeout: the answer runs callbacks of the application, which may block
            if (!mutation) {
                cancelApart();
            }
            if (!dispatch(answer)) {
                answer.run();
            }
            return false;
        }

        /**
         * Cancels on the pool of the scheduler and not on the executor of the operations, which the answer needs: a callback
         * of the application that blocks while it is cancelled must not hold the answer back.
         */
        private void cancelApart() {
            Runnable cancel = () -> inContext(this::cancelAfterTimeOut);
            try {
                scheduler.blocking().execute(cancel);
            } catch (RuntimeException e) {
                // not the executor of the operations instead: a callback that blocks would hold the answers back
                LOG.warn("The cancellation of a timed-out operation was dropped, because the timeout pool did not take it. Callbacks of the application that cancel the operation did not run.");
            }
        }

        /** Ends the request observers at the time of the timeout, before the client gets the answer. */
        private void endObservers(ExecutionResult result) {
            // a request that graphql-java has not started, such as one that waits for a thread, is observed as a rejected one is
            if (observers != null && claim.answeredByTimeout(result) && !isDone()) {
                ExecutionInput input = baseInput();
                observers.observeUnreached(input.getGraphQLContext(), input.getOperationName(), result);
            }
        }

        private boolean dispatch(Runnable task) {
            return submit(task, scheduler.blocking());
        }

        private void cancelAfterTimeOut() {
            state.cancel();
            state.finished();
            disposeCustomizer();
        }

        @Override
        public void run() {
            occupy();
            try {
                if (state.cancelledBeforeStart()) {
                    complete(cancelled());
                    return;
                }
                inContext(this::start);
            } finally {
                release();
            }
        }

        // the four hooks of an operation that reports its end, see ReportedExecution; nothing to do for the others

        /** A thread has the operation, or will have it. */
        void occupy() {
        }

        /** graphql-java runs the operation, so its result ends it. */
        void fetching() {
        }

        /** Ends the operation where the thread that had it leaves without graphql-java running. */
        void release() {
        }

        void end() {
        }

        private void inContext(Runnable body) {
            PropagatedContext captured = state.propagatedContext();
            if (PropagatedContext.getOrEmpty() == captured) {
                body.run();
                return;
            }
            try (PropagatedContext.Scope ignored = captured.propagate()) {
                body.run();
            }
        }

        private void start() {
            try {
                if (persisted != null && !resolvePersisted()) {
                    return;
                }
                executeAsync(baseInput());
            } catch (Throwable e) {
                completeExceptionally(e);
            }
        }

        /**
         * Turns a persisted-query request into the text that runs, or answers it with a request error.
         *
         * @return false when the operation is answered already
         */
        private boolean resolvePersisted() {
            if (!persisted.applies(data)) {
                return true;
            }
            PersistedQueries.Resolution resolution;
            try {
                resolution = persisted.resolve(data);
            } catch (RuntimeException e) {
                LOG.error("The PersistedQueryStore failed; the operation is answered with an error", e);
                complete(contributorFailed());
                return false;
            }
            if (resolution instanceof PersistedQueries.Resolution.Query resolved) {
                if (!resolved.text().equals(data.getQuery())) {
                    data = data instanceof ExtensionsInvocationData withExtensions
                            ? new ExtensionsInvocationData(resolved.text(), data.getOperationName(), data.getVariables(), withExtensions.getExtensions())
                            : new GraphQLInvocationData(resolved.text(), data.getOperationName(), data.getVariables());
                }
                return true;
            }
            PersistedQueries.Resolution.Failure failure = (PersistedQueries.Resolution.Failure) resolution;
            if (state.response() != null) {
                // a cache must not keep the answer to a hash, which a later request with the text turns into a hit
                state.response().header(HttpHeaders.CACHE_CONTROL, "no-store");
            }
            // no data entry: the operation did not start, so this is a request error (400 under application/graphql-response+json,
            // and an error message of the WebSocket protocols)
            complete(ExecutionResultImpl.newExecutionResult()
                    .addError(GraphqlErrorBuilder.newError().message(failure.message()).extensions(Map.of("code", failure.code())).build())
                    .build());
            return false;
        }

        private ExecutionInput baseInput() {
            ExecutionInput.Builder builder = newInput(data);
            BatchCounters counters = null;
            if (loaders != null) {
                counters = loaders.statistics() ? new BatchCounters() : null;
                builder.dataLoaderRegistry(new LazyDataLoaderRegistry(loaders, state, counters));
            } else if (contributors != null) {
                // graphql-java's own empty registry is immutable, so a contributor could not register a loader in it; the
                // lazy registry over the empty table is mutable and checks a by-name lookup like the registry of an application with loader beans
                builder.dataLoaderRegistry(new LazyDataLoaderRegistry(table, state, null));
            }
            ExecutionInput input = builder.build();
            state.storeIn(input.getGraphQLContext());
            if (counters != null) {
                input.getGraphQLContext().put(DataLoaderBatchStatistics.CONTEXT_KEY, counters);
            }
            return input;
        }

        /**
         * Subscribes the customizer on the subscribing thread, with the subscriber's context; the rest hops. A request that
         * persisted queries judge hops first, so that the store is never called on that thread.
         */
        void startCustomized(ContextView context) {
            if (persisted != null && executor != null && persisted.applies(data)) {
                // the store may block, so its lookup does not run on the subscribing thread, which is the event loop for HTTP
                try {
                    executor.execute(() -> {
                        if (state.cancelledBeforeStart()) {
                            complete(cancelled());
                        } else {
                            inContext(() -> subscribeCustomizer(context));
                        }
                    });
                } catch (RejectedExecutionException e) {
                    reject(e, null);
                } catch (RuntimeException e) {
                    completeExceptionally(e);
                }
                return;
            }
            subscribeCustomizer(context);
        }

        @SuppressWarnings("unchecked")
        private void subscribeCustomizer(ContextView context) {
            try {
                if (persisted != null && !resolvePersisted()) {
                    return;
                }
                ExecutionInput input = baseInput();
                state.executionInput(input);
                state.customizing(true);
                Disposable subscription = Mono.from(customizer.customize(input, state.getHttpRequest(), (MutableHttpResponse<String>) state.response()))
                        .switchIfEmpty(Mono.error(() -> new IllegalStateException("The GraphQLExecutionInputCustomizer "
                                + customizer.getClass().getName() + " published no ExecutionInput")))
                        .contextWrite(context)
                        .subscribe(this::customized, this::completeExceptionally);
                customizerSubscription = subscription;
                if (isDone()) {
                    subscription.dispose();
                }
            } catch (Throwable e) {
                completeExceptionally(e);
            }
        }

        private void customized(ExecutionInput customized) {
            state.customizing(false);
            occupy();
            if (executor != null) {
                try {
                    executor.execute(() -> inContext(() -> executeCustomized(customized)));
                } catch (RejectedExecutionException e) {
                    reject(e, customized);
                    release();
                } catch (RuntimeException e) {
                    completeExceptionally(e);
                    release();
                }
            } else {
                inContext(() -> executeCustomized(customized));
            }
        }

        private void executeCustomized(ExecutionInput customized) {
            occupy();
            try {
                runCustomized(customized);
            } finally {
                release();
            }
        }

        private void runCustomized(ExecutionInput customized) {
            if (state.cancelledBeforeStart()) {
                complete(cancelled());
                return;
            }
            try {
                if (!state.isStoredIn(customized.getGraphQLContext())) {
                    state.storeIn(customized.getGraphQLContext());
                }
                executeAsync(customized);
            } catch (Throwable e) {
                completeExceptionally(e);
            }
        }

        private void executeAsync(ExecutionInput input) {
            PropagatedContext captured = state.propagatedContext();
            state.executionInput(input);
            ExecutionInput contributed = contribute(input);
            if (contributed != null) {
                if (state.isCancelled()) {
                    // the timeout fired while the contributors ran: the client has its answer, so no resolver starts
                    complete(cancelled());
                    return;
                }
                if (fallbackDelayNanos != 0 && !fallbackAfterResolvers && hasLoaders(contributed)) {
                    scheduleDispatchFallback(contributed.getDataLoaderRegistry());
                }
                if (claim != null && observers != null) {
                    contributed.getGraphQLContext().put(TimeoutClaim.class, claim);
                }
                if (claim != null && responseTimeout != null) {
                    // read by the document guard, when a late answer has to know what runs
                    contributed.getGraphQLContext().put(TimeoutClaim.SELECTION, claim);
                }
                if (state.propagatedContext() == captured) {
                    fetch(contributed);
                } else {
                    // a contributor added an element: the resolvers start in the context that has it
                    inContext(() -> fetch(contributed));
                }
            }
        }

        private void fetch(ExecutionInput input) {
            CompletableFuture<ExecutionResult> execution = graphQL.executeAsync(input);
            fetching();
            execution.whenComplete(this);
            if (fallbackDelayNanos != 0 && fallbackAfterResolvers && !execution.isDone() && hasLoaders(input)) {
                scheduleDispatchFallback(input.getDataLoaderRegistry());
            }
            if (responseTimeout != null && !execution.isDone()) {
                boolean file = holdsFile(input.getVariables());
                // from here: the root resolvers have returned
                new LateAnswer(execution, file).schedule();
            }
        }

        /** Whether the execution has loaders: a batch loader bean, or a loader that the registry holds already. */
        private boolean hasLoaders(ExecutionInput input) {
            return loaders != null || !input.getDataLoaderRegistry().getKeys().isEmpty();
        }

        /** Starts the timer that dispatches the registry until this execution is done, however it ends. */
        private void scheduleDispatchFallback(DataLoaderRegistry registry) {
            DispatchFallback fallback = new DispatchFallback(registry);
            ScheduledFuture<?> timer = scheduler.scheduleRepeating(fallback, fallbackDelayNanos, fallbackPeriodNanos);
            fallback.timer = timer;
            whenOver(() -> timer.cancel(false));
        }

        /** Runs the context contributors, then the input contributors, in order; null when one failed and the result is already answered. */
        private @Nullable ExecutionInput contribute(ExecutionInput input) {
            if (contributors != null) {
                for (GraphQLContextContributor contributor : contributors) {
                    try {
                        contributor.contribute(input.getGraphQLContext(), state);
                    } catch (Exception e) {
                        answerContributorFailure(e, GraphQLContextContributor.class, contributor);
                        return null;
                    }
                }
            }
            ExecutionInput current = input;
            if (inputContributors != null) {
                for (GraphQLExecutionInputContributor contributor : inputContributors) {
                    try {
                        ExecutionInput contributed = contributor.contribute(current, state);
                        if (contributed == null) {
                            throw new IllegalStateException("returned null instead of an ExecutionInput");
                        }
                        current = keepExecutionState(current, contributed);
                        state.executionInput(current);
                    } catch (Exception e) {
                        answerContributorFailure(e, GraphQLExecutionInputContributor.class, contributor);
                        return null;
                    }
                }
            }
            return current;
        }

        /**
         * A contributor may return a fresh input. The execution keeps the registry that the input had before it, and gets
         * the entries of its context that the fresh context lacks: the library's state, the values of the context contributors.
         */
        private static ExecutionInput keepExecutionState(ExecutionInput before, ExecutionInput contributed) {
            GraphQLContext kept = before.getGraphQLContext();
            GraphQLContext context = contributed.getGraphQLContext();
            if (context != kept) {
                kept.stream().filter(entry -> !context.hasKey(entry.getKey())).forEach(entry -> context.put(entry.getKey(), entry.getValue()));
            }
            DataLoaderRegistry registry = before.getDataLoaderRegistry();
            return contributed.getDataLoaderRegistry() == registry ? contributed : contributed.transform(builder -> builder.dataLoaderRegistry(registry));
        }

        private void answerContributorFailure(Exception e, Class<?> type, Object contributor) {
            if (e instanceof GraphQLError error) {
                complete(ExecutionResultImpl.newExecutionResult().data(null).addError(error).build());
            } else {
                LOG.error("The {} {} failed; the operation is answered with an error", type.getSimpleName(), contributor.getClass().getName(), e);
                complete(contributorFailed());
            }
        }

        @Override
        public void accept(ExecutionResult executionResult, Throwable failure) {
            // before the answer: whoever receives it sees that nothing runs any more
            end();
            try {
                answer(executionResult, failure);
            } catch (Throwable e) {
                // what this step throws is lost with the future of whenComplete, and the request would never be answered
                completeExceptionally(e);
            }
        }

        private void answer(ExecutionResult executionResult, @Nullable Throwable failure) {
            state.finished();
            if (failure == null) {
                complete(OutputErrors.withoutValues(executionResult));
                return;
            }
            Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
            if (cause instanceof GraphQLError error) {
                // a fault of the request, such as an unknown operation name: a result with no data entry, like a validation error.
                // Or a scalar that failed to write a value with another exception than the one that fails a field alone.
                complete(ExecutionResultImpl.newExecutionResult()
                        .addError(OutputErrors.thrownWhileWriting(cause) ? OutputErrors.failure(cause) : error)
                        .build());
            } else {
                completeExceptionally(failure);
            }
        }

        /**
         * @param e          what the executor threw
         * @param customized the input of the application's customizer when it returned one already, else null
         */
        void reject(RejectedExecutionException e, @Nullable ExecutionInput customized) {
            LOG.warn("The executor '{}' rejected an operation, which is answered with EXECUTION_REJECTED: {}", executorName, e.toString());
            // when the timeout has claimed the outcome already, it answers, and the status of the rejection must not be set
            boolean owns = claim == null || claim.completes();
            ExecutionResult result = operationFailure(GraphQLExecutionErrors.EXECUTION_REJECTED, "The server could not accept the request: its executor rejected it.",
                    owns ? rejectedStatus : null, state.response());
            if (customized != null) {
                // the errors customizers see the input that would have run, with or without observers
                state.executionInput(customized);
            }
            // before the completion, as for an execution: the observers have seen the request when the client gets the answer
            if (observers != null && owns && !isDone()) {
                observeRejected(customized, result);
            }
            complete(result);
        }

        /**
         * Reports a rejected operation to the observers, with a GraphQL context that holds the execution state. The contributors
         * do not run: they are application code, and this can be the thread that receives the requests.
         */
        private void observeRejected(@Nullable ExecutionInput customized, ExecutionResult result) {
            inContext(() -> {
                ExecutionInput input = customized != null ? customized : newInput(data).build();
                state.storeIn(input.getGraphQLContext());
                state.executionInput(input);
                observers.observeUnreached(input.getGraphQLContext(), input.getOperationName(), result);
            });
        }

        /**
         * One tick of the dispatch fallback. The timer thread touches no loader: it only starts the check of the execution on
         * a virtual thread, and does nothing while the check of the previous tick is still running, so ticks never pile up
         * behind a slow check or batch. The check does nothing after the timeout fired or the client went away, and when no
         * loader of the registry has a queued key, so an idle execution adds no task to the executor of the operations;
         * otherwise it submits the dispatch to that executor, or runs it on its own thread when there is none.
         * The check can block: on java-dataloader 3 the depth of a loader takes the monitor that {@code load} holds
         * while it runs the load function of a loader with batching disabled. A virtual thread does not pin its carrier on
         * that monitor (JDK 24 and later), and the {@code submitted} flag allows one check per execution, so a blocked check
         * delays the fallback of this execution only. It takes nothing from the bounded pool of the scheduler, which the
         * work of timed-out operations shares, and never delays the timers. A subscription is covered only until its
         * publisher is returned: the result completes then and the timer stops, so a chained load inside an event is not
         * dispatched.
         */
        private final class DispatchFallback implements Runnable {

            private static final String CHECK_THREAD = "graphql-tools-dispatch-fallback";

            private final DataLoaderRegistry registry;
            /**
             * True from the start of a check until it, and the dispatch it submitted, end. An executor that accepts a
             * task and silently drops it, without throwing, leaves this set, and no further tick of this execution hands off.
             */
            private final AtomicBoolean submitted = new AtomicBoolean();
            /** Set right after the timer is scheduled; a tick that comes before leaves the end to the next one. */
            private volatile @Nullable ScheduledFuture<?> timer;

            DispatchFallback(DataLoaderRegistry registry) {
                this.registry = registry;
            }

            @Override
            public void run() {
                if (isOver() || state.isCancelled()) {
                    // a method that does not return keeps the result of a cancelled execution open, so the tick ends itself
                    ScheduledFuture<?> own = timer;
                    if (own != null) {
                        own.cancel(false);
                    }
                    return;
                }
                if (!submitted.compareAndSet(false, true)) {
                    return;
                }
                try {
                    Thread.ofVirtual().name(CHECK_THREAD).start(this::check);
                } catch (RuntimeException e) {
                    submitted.set(false);
                    LOG.debug("The DataLoader dispatch fallback could not start its check: {}", e.toString());
                }
            }

            private void check() {
                boolean dispatching = false;
                try {
                    if (!isOver() && !state.isCancelled() && registry.dispatchDepth() > 0) {
                        if (executor == null) {
                            dispatching = true;
                            dispatchAll();
                        } else {
                            executor.execute(this::dispatchAll);
                            dispatching = true;
                        }
                    }
                } catch (RuntimeException e) {
                    LOG.debug("The DataLoader dispatch fallback did not dispatch: {}", e.toString());
                } finally {
                    if (!dispatching) {
                        submitted.set(false);
                    }
                }
            }

            private void dispatchAll() {
                try {
                    if (!isOver() && !state.isCancelled()) {
                        inContext(registry::dispatchAll);
                    }
                } catch (RuntimeException e) {
                    LOG.warn("The DataLoader dispatch fallback failed; the next tick tries again", e);
                } finally {
                    submitted.set(false);
                }
            }
        }

        /**
         * The timer of {@code execution.response-timeout}, one object with one callback on the execution however often it
         * looks again.
         */
        private final class LateAnswer implements Runnable, BiConsumer<ExecutionResult, Throwable> {

            private final CompletableFuture<ExecutionResult> execution;
            private final boolean file;
            private volatile ScheduledFuture<?> timer;

            private LateAnswer(CompletableFuture<ExecutionResult> execution, boolean file) {
                this.execution = execution;
                this.file = file;
            }

            private void schedule() {
                arm();
                execution.whenComplete(this);
            }

            private void arm() {
                timer = scheduler.scheduleTimeout(this, responseTimeout.toNanos());
            }

            @Override
            public void run() {
                if (answerTooLate(execution, file)) {
                    arm();
                }
            }

            @Override
            public void accept(ExecutionResult result, Throwable failure) {
                // a timer armed at the same moment finds the execution done and does not arm another one
                timer.cancel(false);
            }
        }
    }

    /**
     * An operation whose caller is told when nothing of it runs any more, which its result does not say. A class of its own,
     * so that an operation over HTTP carries none of this.
     */
    private final class ReportedExecution extends Execution {

        private final CompletableFuture<Void> ended;

        /**
         * True while a thread has the operation or will have it, and from the start of graphql-java until its result: the
         * future of the operation can be done before that, because it was cancelled or timed out.
         */
        private volatile boolean occupied;
        private volatile boolean fetched;

        ReportedExecution(GraphQLInvocationData data, ExecutionState state, @Nullable TimeoutClaim claim,
                          CompletableFuture<Void> ended) {
            super(data, state, claim);
            this.ended = ended;
            whenComplete((result, failure) -> {
                if (!occupied) {
                    ended.complete(null);
                }
            });
        }

        @Override
        void occupy() {
            occupied = true;
        }

        @Override
        void fetching() {
            fetched = true;
        }

        @Override
        void release() {
            if (!fetched) {
                occupied = false;
                if (isDone()) {
                    end();
                }
            }
        }

        @Override
        void end() {
            ended.complete(null);
        }
    }

}
