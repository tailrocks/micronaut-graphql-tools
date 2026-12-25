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
package io.micronaut.graphql.tools.internal.resolver;

import graphql.GraphQLContext;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.execution.AbortExecutionException;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLNamedType;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.type.Argument;
import io.micronaut.core.type.Executable;
import io.micronaut.graphql.tools.binding.internal.rules.ArgumentVerdict.SlotKind;
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.MutableHttpResponse;
import io.micronaut.graphql.tools.input.ArgumentValue;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;
import io.micronaut.graphql.tools.internal.execution.LazyDataLoaderRegistry;
import io.micronaut.graphql.tools.internal.execution.SuspendInvoker;
import io.micronaut.graphql.tools.internal.wiring.GeneratedBindingsIndex;
import io.micronaut.graphql.tools.internal.execution.shared.SharedPartitionException;
import io.micronaut.graphql.tools.binding.BindingCode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import io.micronaut.graphql.tools.internal.input.InputConversionException;
import io.micronaut.graphql.tools.internal.input.ValueConverter;
import io.micronaut.graphql.tools.internal.input.ValueConverters;

/**
 * @author Alexey Zhokhov
 */
@Internal
public class MicronautExecutableMethodDataFetcher implements DataFetcher<Object>, GraphQLGeneratedBindings.ArgumentReader {

    /**
     * The {@code extensions.code} of the error that a value which does not convert becomes.
     */
    public static final String INPUT_CONVERSION_FAILED = "INPUT_CONVERSION_FAILED";

    private static final Logger LOG = LoggerFactory.getLogger(MicronautExecutableMethodDataFetcher.class);

    private static final Object[] NO_ARGUMENTS = new Object[0];

    private static final int SOURCE = 0;
    private static final int DATA_FETCHING_ENVIRONMENT = 1;
    private static final int ARGUMENT_VALUE = 2;
    private static final int INPUT_VALUE = 3;
    private static final int DATA_LOADER = 4;
    private static final int CONTEXT = 5;
    private static final int CONTEXT_VALUE = 6;
    private static final int SELECTION_SET = 7;
    private static final int LOCALE = 8;
    private static final int PRINCIPAL = 9;
    private static final int REQUEST = 10;
    private static final int RESPONSE = 11;
    private static final int OPTIONAL_RESPONSE = 12;

    private final Executable<Object, ?> executable;
    private final int[] kinds;
    private final String[] names;
    private final ValueConverter[] converters;
    private final int[] loaders;
    private final Class<? extends Principal>[] principalTypes;
    private final Class<?>[] contextTypes;
    private final boolean needsState;
    private final Object instance;
    private final PerCallResolver perCall;
    @Nullable
    private final SuspendInvoker suspendInvoker;

    public MicronautExecutableMethodDataFetcher(
            Executable<Object, ?> executable,
            List<ArgumentDefinition> argumentDefinitions,
            @Nullable Object instance
    ) {
        this(executable, argumentDefinitions, instance, null);
    }

    /**
     * @param executable          the method
     * @param argumentDefinitions how each parameter of the method is bound
     * @param instance            the resolver instance, or null when the source or a per-call supplier is the target
     * @param suspendInvoker      starts the coroutine of a Kotlin {@code suspend} method and returns its stage, or null for a
     *                            method that is not {@code suspend}: such a field pays a null check and nothing more
     */
    public MicronautExecutableMethodDataFetcher(
            Executable<Object, ?> executable,
            List<ArgumentDefinition> argumentDefinitions,
            @Nullable Object instance,
            @Nullable SuspendInvoker suspendInvoker
    ) {
        this.executable = executable;
        this.suspendInvoker = suspendInvoker;
        int size = argumentDefinitions.size();
        this.kinds = new int[size];
        this.names = new String[size];
        this.converters = new ValueConverter[size];
        this.loaders = new int[size];
        this.principalTypes = principalTypes(size);
        this.contextTypes = new Class<?>[size];
        boolean state = false;
        for (int i = 0; i < size; i++) {
            ArgumentDefinition argumentDefinition = argumentDefinitions.get(i);
            names[i] = argumentDefinition.getName();
            if (argumentDefinition.isSourceArgument()) {
                kinds[i] = SOURCE;
            } else if (argumentDefinition.isDataFetchingEnvironmentArgument()) {
                kinds[i] = DATA_FETCHING_ENVIRONMENT;
            } else if (argumentDefinition.isDataLoaderArgument()) {
                kinds[i] = DATA_LOADER;
                loaders[i] = argumentDefinition.getDataLoaderIndex();
            } else if (argumentDefinition.getKind() != SlotKind.ARGUMENT) {
                kinds[i] = switch (argumentDefinition.getKind()) {
                    case CONTEXT -> CONTEXT;
                    case CONTEXT_VALUE -> CONTEXT_VALUE;
                    case SELECTION_SET -> SELECTION_SET;
                    case LOCALE -> LOCALE;
                    case PRINCIPAL -> PRINCIPAL;
                    case REQUEST -> REQUEST;
                    case RESPONSE -> RESPONSE;
                    default -> OPTIONAL_RESPONSE;
                };
                principalTypes[i] = argumentDefinition.getPrincipalType();
                contextTypes[i] = argumentDefinition.getContextValueType();
                state |= kinds[i] >= PRINCIPAL;
            } else {
                Argument<?> argument = argumentDefinition.getInputValueArgument().orElseThrow();
                boolean argumentValue = ArgumentValue.class.equals(argument.getType());
                kinds[i] = argumentValue ? ARGUMENT_VALUE : INPUT_VALUE;
                ValueConverter converter = argumentDefinition.getConverter();
                converters[i] = converter == ValueConverters.IDENTITY ? null : converter;
            }
        }
        this.needsState = state;
        this.perCall = instance instanceof PerCallResolver resolver ? resolver : null;
        this.instance = perCall == null ? instance : null;
    }

    @Override
    public Object get(DataFetchingEnvironment environment) throws Exception {
        int size = kinds.length;
        // a suspend method has one more parameter than the field has arguments: the continuation, which the invoker fills
        Object[] arguments = suspendInvoker != null ? new Object[size + 1] : size == 0 ? NO_ARGUMENTS : new Object[size];

        ExecutionState state = ExecutionState.of(environment.getGraphQlContext());
        int i = 0;
        try {
            for (; i < size; i++) {
                arguments[i] = argument(environment, state, i);
            }
        } catch (DataLoaderUnavailableException e) {
            return dataLoaderUnavailable(environment, e);
        } catch (ContextValueException e) {
            return contextValueFailure(environment, e);
        } catch (ResponseUnavailableException e) {
            return responseUnavailable(environment, state);
        } catch (SharedPartitionException e) {
            return sharedPartitionUnavailable(environment);
        } catch (RuntimeException e) {
            return inputConversionFailure(environment, names[i], e);
        }

        try {
            Object target = target(environment, state);
            // again after the bean of the call is made: its constructor can take long enough for a timeout to pass
            stopIfCancelled(state);
            return suspendInvoker != null ? suspendInvoker.invoke(executable, target, arguments) : executable.invoke(target, arguments);
        } catch (Error e) {
            return failedField(e);
        }
    }

    /**
     * Invokes the generated resolver call after startup accepted its method and argument plan.
     *
     * @param environment the field environment
     * @param generatedBinding the accepted generated call
     * @return the resolver result
     * @throws Exception when the resolver throws
     */
    protected final Object invokeGenerated(DataFetchingEnvironment environment,
                                           GeneratedBindingsIndex.ResolverBinding generatedBinding) throws Exception {
        try {
            ExecutionState state = ExecutionState.of(environment.getGraphQlContext());
            Object target = target(environment, state);
            stopIfCancelled(state);
            return resolverCall(generatedBinding).invoke(target, environment, this);
        } catch (DataLoaderUnavailableException e) {
            return dataLoaderUnavailable(environment, e);
        } catch (ResponseUnavailableException e) {
            return responseUnavailable(environment, ExecutionState.of(environment.getGraphQlContext()));
        } catch (ArgumentReadFailure e) {
            return inputConversionFailure(environment, names[e.index()], (RuntimeException) e.getCause());
        } catch (Error e) {
            return failedField(e);
        }
    }

    /** The object whose method runs. A bean that is made for the call is not made once the execution was cancelled. */
    private Object target(DataFetchingEnvironment environment, @Nullable ExecutionState state) {
        if (instance != null) {
            return instance;
        }
        if (perCall == null) {
            return environment.getSource();
        }
        stopIfCancelled(state);
        return perCall.supplier().get();
    }

    /**
     * The one place that every resolver method goes through, so that none starts after its execution was cancelled: not a
     * synchronous one, not one behind the executor hop. It costs one lookup in the GraphQL context and allocates nothing.
     */
    private static void stopIfCancelled(@Nullable ExecutionState state) {
        if (state != null && state.isCancelled()) {
            throw new AbortExecutionException("The execution was cancelled");
        }
    }

    /**
     * An {@link Error} of a resolver fails its field, as the same one of a failed future does, so that it reaches the error
     * handling: graphql-java catches only an {@code Exception} that a fetcher throws. An error of the virtual machine stays
     * fatal, except a stack overflow, which leaves the machine usable.
     */
    private static CompletableFuture<Object> failedField(Error error) {
        if (error instanceof VirtualMachineError && !(error instanceof StackOverflowError)) {
            throw error;
        }
        return CompletableFuture.failedFuture(error);
    }

    @SuppressWarnings("unchecked")
    private GraphQLGeneratedBindings.ResolverCall<Object> resolverCall(
            GeneratedBindingsIndex.ResolverBinding generatedBinding) {
        return (GraphQLGeneratedBindings.ResolverCall<Object>) generatedBinding.call();
    }

    @Override
    public Object read(DataFetchingEnvironment environment, int slot) {
        if (slot < 0 || slot >= kinds.length) {
            throw new IndexOutOfBoundsException("Generated resolver parameter slot " + slot + " is outside 0.."
                    + (kinds.length - 1));
        }
        try {
            ExecutionState state = needsState ? ExecutionState.of(environment.getGraphQlContext()) : null;
            return argument(environment, state, slot);
        } catch (DataLoaderUnavailableException | ResponseUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ArgumentReadFailure(slot, e);
        }
    }

    private Object argument(DataFetchingEnvironment environment, @Nullable ExecutionState state, int index) {
        return switch (kinds[index]) {
            case SOURCE -> environment.getSource();
            case DATA_FETCHING_ENVIRONMENT -> environment;
            case CONTEXT -> environment.getGraphQlContext();
            case CONTEXT_VALUE -> contextTypes[index] == null ? environment.getGraphQlContext().get(names[index])
                    : contextValueByType(environment.getGraphQlContext(), contextTypes[index], names[index]);
            case SELECTION_SET -> environment.getSelectionSet();
            case LOCALE -> environment.getLocale();
            case PRINCIPAL -> principal(state, principalTypes[index]);
            case REQUEST -> state == null ? null : state.getHttpRequest();
            case RESPONSE -> response(state);
            case OPTIONAL_RESPONSE -> state == null ? Optional.empty() : state.getHttpResponse();
            case DATA_LOADER -> {
                // by index, from the registry of this execution: no string lookup, and the loader is created on first use
                if (environment.getDataLoaderRegistry() instanceof LazyDataLoaderRegistry registry) {
                    yield registry.loader(loaders[index]);
                }
                throw new DataLoaderUnavailableException();
            }
            case ARGUMENT_VALUE -> {
                // graphql-java leaves an argument out of the map only if the client did not provide it and the
                // schema declares no default value for it
                if (environment.containsArgument(names[index])) {
                    yield ArgumentValue.ofNullable(convert(index, environment.getArgument(names[index])));
                }
                yield ArgumentValue.omitted();
            }
            default -> convert(index, environment.getArgument(names[index]));
        };
    }

    private static Object response(@Nullable ExecutionState state) {
        MutableHttpResponse<?> response = state == null ? null : state.response();
        if (response == null) {
            throw new ResponseUnavailableException();
        }
        return response;
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Principal>[] principalTypes(int size) {
        return (Class<? extends Principal>[]) new Class<?>[size];
    }

    @Nullable
    private static Object principal(@Nullable ExecutionState state, Class<? extends Principal> type) {
        HttpRequest<?> request = state == null ? null : state.getHttpRequest();
        return request == null ? null : request.getUserPrincipal(type).orElse(null);
    }

    private static DataFetcherResult<Object> responseUnavailable(DataFetchingEnvironment environment,
                                                                 @Nullable ExecutionState state) {
        String coordinate = ((GraphQLNamedType) environment.getParentType()).getName() + "."
                + environment.getFieldDefinition().getName();
        String transport = state == null ? "this call" : switch (state.getTransport()) {
            case WEBSOCKET -> "a WebSocket operation";
            case DIRECT -> "a call without a request";
            default -> "this operation";
        };
        GraphQLError error = GraphqlErrorBuilder.newError(environment)
                .message("The HTTP response of " + coordinate + " is unavailable: " + transport
                        + " has none. Declare the parameter as Optional<MutableHttpResponse<?>> to run over both HTTP and WebSocket.")
                .extensions(Map.of("code", "HTTP_RESPONSE_UNAVAILABLE"))
                .build();
        return DataFetcherResult.newResult().error(error).build();
    }

    /**
     * Finds the single value of the context that is an instance of the type: a type check per entry, no reflection.
     */
    private static Object contextValueByType(GraphQLContext context, Class<?> type, String parameter) {
        List<String> keys = new ArrayList<>(2);
        Object found = null;
        for (Map.Entry<Object, Object> entry : (Iterable<Map.Entry<Object, Object>>) context.stream()::iterator) {
            if (type.isInstance(entry.getValue())) {
                keys.add(String.valueOf(entry.getKey()));
                found = entry.getValue();
            }
        }
        if (keys.size() != 1) {
            keys.sort(null);
            throw new ContextValueException(parameter, type, keys);
        }
        return found;
    }

    private static DataFetcherResult<Object> contextValueFailure(DataFetchingEnvironment environment,
                                                                 ContextValueException failure) {
        String coordinate = ((GraphQLNamedType) environment.getParentType()).getName() + "."
                + environment.getFieldDefinition().getName();
        boolean absent = failure.keys.isEmpty();
        GraphQLError error = GraphqlErrorBuilder.newError(environment)
                .message("The context value of parameter " + failure.parameter + " of " + coordinate + " cannot be read by its type "
                        + failure.type.getName() + ": " + (absent ? "the GraphQL context holds no value of that type."
                        : "the GraphQL context holds several values of that type, under the keys " + failure.keys + "."))
                .extensions(Map.of("code", absent ? "CONTEXT_VALUE_ABSENT" : "CONTEXT_VALUE_AMBIGUOUS"))
                .build();
        return DataFetcherResult.newResult().error(error).build();
    }

    /** The partitioner failed: the detail goes to the log, the client gets the code and no partitioner internals. */
    private static DataFetcherResult<Object> sharedPartitionUnavailable(DataFetchingEnvironment environment) {
        String coordinate = ((GraphQLNamedType) environment.getParentType()).getName() + "."
                + environment.getFieldDefinition().getName();
        LOG.error("{} needs a DataLoader with a shared cache that is split by partition, and the partition of this execution is unavailable (see the partitioner failure above)", coordinate);
        GraphQLError error = GraphqlErrorBuilder.newError(environment)
                .message(BindingCode.SHARED_DATA_LOADER_PARTITIONER.tag("The shared DataLoader cache of " + coordinate
                        + " is unavailable: the partition of this execution could not be named."))
                .extensions(Map.of("code", "SHARED_CACHE_PARTITION_UNAVAILABLE"))
                .build();
        return DataFetcherResult.newResult().error(error).build();
    }

    private static DataFetcherResult<Object> dataLoaderUnavailable(DataFetchingEnvironment environment,
                                                                   DataLoaderUnavailableException failure) {
        ExecutionState state = ExecutionState.of(environment.getGraphQlContext());
        String customizer = state == null ? null : state.customizer();
        String coordinate = ((GraphQLNamedType) environment.getParentType()).getName() + "."
                + environment.getFieldDefinition().getName();
        LOG.error("{} needs a DataLoader of the library, and the DataLoaderRegistry of the ExecutionInput is not the library's: {}",
                coordinate, customizer == null
                        ? "something replaced it" : "the GraphQLExecutionInputCustomizer " + customizer + " replaced it");
        GraphQLError error = GraphqlErrorBuilder.newError(environment)
                .message("The DataLoader of " + coordinate + " is unavailable: the DataLoaderRegistry of this execution was replaced"
                        + (customizer == null ? "." : " by the GraphQLExecutionInputCustomizer " + customizer + "."))
                .extensions(Map.of("code", "DATA_LOADER_UNAVAILABLE"))
                .build();
        return DataFetcherResult.newResult().error(error).build();
    }

    private Object convert(int index, Object value) {
        ValueConverter converter = converters[index];
        return converter == null ? value : converter.convert(value);
    }

    /**
     * A value that does not convert becomes an error of the field, not an exception: the client gets the argument and
     * the problem in GraphQL terms, the log gets the cause.
     */
    private static DataFetcherResult<Object> inputConversionFailure(DataFetchingEnvironment environment, String argument,
                                                                    RuntimeException failure) {
        InputConversionException conversion = failure instanceof InputConversionException known ? known
                : new InputConversionException("the value could not be converted", String.valueOf(failure.getMessage()),
                failure);
        String coordinate = ((GraphQLNamedType) environment.getParentType()).getName() + "."
                + environment.getFieldDefinition().getName() + "(" + argument + ")";
        List<Object> inputPath = conversion.getPath();
        StringBuilder message = new StringBuilder("Invalid value for argument ").append(coordinate);
        if (!inputPath.isEmpty()) {
            message.append(" at ");
            for (Object place : inputPath) {
                if (place instanceof Integer) {
                    message.append('[').append(place).append(']');
                } else {
                    message.append(message.charAt(message.length() - 1) == ' ' ? "" : ".").append(place);
                }
            }
        }
        message.append(": ").append(conversion.getDetail()).append('.');
        if (LOG.isDebugEnabled()) {
            LOG.debug("{}: {}", message, conversion.getMessage(), failure);
        }
        GraphQLError error = GraphqlErrorBuilder.newError(environment)
                .message(message.toString())
                .extensions(Map.of("code", INPUT_CONVERSION_FAILED, "coordinate", coordinate, "inputPath", inputPath))
                .build();
        return DataFetcherResult.newResult().error(error).build();
    }

    /** The operation has no HTTP response: it did not arrive over HTTP. */
    private static final class ResponseUnavailableException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        ResponseUnavailableException() {
            super(null, null, false, false);
        }
    }

    private static final class ArgumentReadFailure extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final int index;

        ArgumentReadFailure(int index, RuntimeException cause) {
            super(cause);
            this.index = index;
        }

        int index() {
            return index;
        }
    }

    /** The registry of the execution is not the library's: an application's customizer replaced it. */
    private static final class DataLoaderUnavailableException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        DataLoaderUnavailableException() {
            super(null, null, false, false);
        }
    }

    private static final class ContextValueException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final transient String parameter;
        private final transient Class<?> type;
        private final transient List<String> keys;

        ContextValueException(String parameter, Class<?> type, List<String> keys) {
            super(null, null, false, false);
            this.parameter = parameter;
            this.type = type;
            this.keys = keys;
        }
    }
}
