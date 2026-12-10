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
package io.micronaut.graphql.tools.internal.execution.timeout;

import graphql.GraphqlErrorException;
import graphql.TrivialDataFetcher;
import graphql.execution.ExecutionStepInfo;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.language.OperationDefinition;
import graphql.schema.DataFetcher;
import graphql.schema.DataFetchingEnvironment;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.propagation.PropagatedContext;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.execution.ExecutionState;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * The per-field timeout ({@code execution.field-timeout} and {@code execution.field-timeouts}). It wraps the fetcher of a
 * field that has a timeout, and only the result of that fetcher that is still pending: a result that is already complete,
 * a plain value and a trivial (property) fetcher pass through without a timer, so the timer bounds the wait, not the work.
 * For a pending result it schedules one timer on the {@link TimeoutScheduler} and returns a new future. The result
 * completes it and cancels the timer; the timer, if it fires first, completes it with a
 * {@value #CODE} error, and the late result of the resolver is dropped. The resolver is not interrupted. The timer thread
 * only submits: the failure is delivered on the executor of the operation, or on the bounded pool of the scheduler, because
 * what follows it is code of the application (error mappers). The fields of a subscription are not timed.
 *
 * <p>The instrumentation is created only when a timeout is configured ({@link #create}); the timeouts are resolved against
 * the schema once, into one map from object type and field name to nanoseconds, so a field costs two lookups.</p>
 */
@Internal
public final class FieldTimeoutInstrumentation extends SimplePerformantInstrumentation {

    /** The code of the error of a field that did not complete in time. */
    public static final String CODE = "FIELD_TIMEOUT";

    private static final String KEY = GraphQLToolsConfiguration.PREFIX + ".execution.field-timeouts";

    private final TimeoutScheduler scheduler;
    private final long defaultNanos;
    private final Map<String, Map<String, Long>> byType;

    private FieldTimeoutInstrumentation(TimeoutScheduler scheduler, long defaultNanos, Map<String, Map<String, Long>> byType) {
        this.scheduler = scheduler;
        this.defaultNanos = defaultNanos;
        this.byType = byType;
    }

    /**
     * @param schema        the schema that the timeouts are checked against
     * @param configuration the execution configuration
     * @param scheduler     the scheduler of the timers
     * @return the instrumentation, or {@code null} when neither key is set
     * @throws ConfigurationException when a key names no field of an object or interface type (or several fields, once case, hyphens and
     *         underscores are ignored), names a field twice, or names a root field of a subscription
     */
    @Nullable
    public static FieldTimeoutInstrumentation create(GraphQLSchema schema, GraphQLToolsConfiguration.ExecutionConfiguration configuration,
                                                     TimeoutScheduler scheduler) {
        Duration defaultTimeout = configuration.getFieldTimeout();
        Map<String, Duration> entries = configuration.getFieldTimeouts();
        if (defaultTimeout == null && entries.isEmpty()) {
            return null;
        }
        Map<String, Map<String, Long>> byType = new HashMap<>();
        // each key is matched to a coordinate of the schema first, so that two keys for one field are found
        Map<String, Long> located = new HashMap<>();
        Map<String, String> keyOf = new HashMap<>();
        Map<String, List<String>> index = null;
        for (Map.Entry<String, Duration> entry : entries.entrySet()) {
            String key = entry.getKey();
            if (!exists(schema, key)) {
                if (index == null) {
                    index = index(schema);
                }
                String coordinate = match(key, index);
                String previous = keyOf.put(coordinate, key);
                if (previous != null) {
                    throw duplicate(coordinate, previous, key);
                }
                located.put(coordinate, entry.getValue().toNanos());
            } else {
                String previous = keyOf.put(key, key);
                if (previous != null) {
                    throw duplicate(key, previous, key);
                }
                located.put(key, entry.getValue().toNanos());
            }
        }
        // an entry of an interface first, so that an entry of an object type wins over it
        for (int pass = 0; pass < 2; pass++) {
            for (Map.Entry<String, Long> entry : located.entrySet()) {
                resolve(schema, entry.getKey(), entry.getValue(), pass == 0, byType);
            }
        }
        return new FieldTimeoutInstrumentation(scheduler, defaultTimeout == null ? 0 : defaultTimeout.toNanos(), byType);
    }

    private static ConfigurationException duplicate(String coordinate, String first, String second) {
        return new ConfigurationException(KEY + "[" + first + "] and " + KEY + "[" + second + "] name the same field, " + coordinate
                + ": set it once");
    }

    private static boolean exists(GraphQLSchema schema, String key) {
        int dot = key.indexOf('.');
        if (dot < 1 || dot == key.length() - 1) {
            return false;
        }
        GraphQLType type = schema.getType(key.substring(0, dot));
        return type instanceof GraphQLFieldsContainer container && container.getFieldDefinition(key.substring(dot + 1)) != null;
    }

    /** The coordinates of the object and interface types, by their spelling without case, hyphens and underscores. */
    private static Map<String, List<String>> index(GraphQLSchema schema) {
        Map<String, List<String>> index = new HashMap<>();
        for (GraphQLNamedType type : schema.getAllTypesAsList()) {
            if (type instanceof GraphQLFieldsContainer container && !type.getName().startsWith("__")) {
                for (GraphQLFieldDefinition field : container.getFieldDefinitions()) {
                    index.computeIfAbsent(plain(type.getName() + "." + field.getName()), key -> new ArrayList<>())
                            .add(type.getName() + "." + field.getName());
                }
            }
        }
        return index;
    }

    // a properties source delivers a key with each capital letter and underscore turned into a hyphen: the case is lost
    private static String match(String key, Map<String, List<String>> index) {
        String full = KEY + "[" + key + "]";
        int dot = key.indexOf('.');
        if (dot < 1 || dot == key.length() - 1 || key.indexOf('.', dot + 1) >= 0) {
            throw new ConfigurationException(full + " is not a schema coordinate: write it as Type.field, for example Query.books");
        }
        List<String> matches = index.get(plain(key));
        if (matches == null) {
            throw new ConfigurationException(full + " names a field that the schema does not have (a key from a properties file is matched to the"
                    + " schema ignoring case, hyphens and underscores)");
        }
        if (matches.size() > 1) {
            throw new ConfigurationException(full + " matches more than one field of the schema once case, hyphens and underscores are ignored: "
                    + String.join(", ", matches) + ". Write the key in a YAML file, where it keeps its case, to tell them apart");
        }
        return matches.get(0);
    }

    private static String plain(String name) {
        StringBuilder plain = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c != '-' && c != '_') {
                plain.append(Character.toLowerCase(c));
            }
        }
        return plain.toString();
    }

    private static void resolve(GraphQLSchema schema, String coordinate, long nanos, boolean interfaces, Map<String, Map<String, Long>> byType) {
        String key = KEY + "[" + coordinate + "]";
        int dot = coordinate.indexOf('.');
        if (dot < 1 || dot == coordinate.length() - 1 || coordinate.indexOf('.', dot + 1) >= 0) {
            throw new ConfigurationException(key + " is not a schema coordinate: write it as Type.field, for example Query.books");
        }
        String typeName = coordinate.substring(0, dot);
        String fieldName = coordinate.substring(dot + 1);
        GraphQLType type = schema.getType(typeName);
        GraphQLFieldDefinition field;
        if (type instanceof GraphQLObjectType object) {
            if (interfaces) {
                return;
            }
            field = object.getFieldDefinition(fieldName);
            GraphQLObjectType subscription = schema.getSubscriptionType();
            if (field != null && subscription != null && subscription.getName().equals(typeName)) {
                throw new ConfigurationException(key + " names a field of the subscription type: the fields of a subscription are not timed");
            }
            if (field != null) {
                byType.computeIfAbsent(typeName, name -> new HashMap<>()).put(fieldName, nanos);
            }
        } else if (type instanceof GraphQLInterfaceType contract) {
            field = contract.getFieldDefinition(fieldName);
            if (field != null && interfaces) {
                for (GraphQLObjectType implementation : schema.getImplementations(contract)) {
                    byType.computeIfAbsent(implementation.getName(), name -> new HashMap<>()).put(fieldName, nanos);
                }
            }
        } else {
            throw new ConfigurationException(key + " names " + (type == null ? "a type that the schema does not have" : "a type that is neither an object nor an interface"));
        }
        if (field == null) {
            throw new ConfigurationException(key + " names a field that the type " + typeName + " does not have");
        }
    }

    /**
     * @param typeName  an object type
     * @param fieldName a field of the type
     * @return the timeout of the field in nanoseconds, or 0 for none
     */
    public long nanosOf(String typeName, String fieldName) {
        Map<String, Long> fields = byType.get(typeName);
        Long own = fields == null ? null : fields.get(fieldName);
        return own != null ? own : defaultNanos;
    }

    @Override
    public DataFetcher<?> instrumentDataFetcher(DataFetcher<?> dataFetcher, InstrumentationFieldFetchParameters parameters,
                                                InstrumentationState state) {
        if (dataFetcher instanceof TrivialDataFetcher) {
            return dataFetcher;
        }
        ExecutionStepInfo step = parameters.getExecutionStepInfo();
        String typeName = step.getObjectType().getName();
        String fieldName = step.getFieldDefinition().getName();
        long nanos = nanosOf(typeName, fieldName);
        if (nanos <= 0 || parameters.getExecutionContext().getOperationDefinition().getOperation() == OperationDefinition.Operation.SUBSCRIPTION) {
            return dataFetcher;
        }
        return new TimedFetcher(dataFetcher, nanos, typeName, fieldName);
    }

    private final class TimedFetcher implements DataFetcher<Object> {

        private final DataFetcher<?> delegate;
        private final long nanos;
        private final String typeName;
        private final String fieldName;

        TimedFetcher(DataFetcher<?> delegate, long nanos, String typeName, String fieldName) {
            this.delegate = delegate;
            this.nanos = nanos;
            this.typeName = typeName;
            this.fieldName = fieldName;
        }

        @Override
        public Object get(DataFetchingEnvironment environment) throws Exception {
            Object result = delegate.get(environment);
            if (!(result instanceof CompletionStage<?> stage) || done(stage)) {
                return result;
            }
            CompletableFuture<Object> timed = new CompletableFuture<>();
            TimeoutClaim claim = new TimeoutClaim();
            ExecutionState execution = ExecutionState.of(environment.getGraphQlContext());
            ScheduledFuture<?> timer = scheduler.scheduleTimeout(() -> expire(timed, claim, execution), nanos);
            stage.whenComplete((value, failure) -> {
                timer.cancel(false);
                if (!claim.completes()) {
                    return;
                }
                if (failure != null) {
                    timed.completeExceptionally(failure);
                } else {
                    timed.complete(value);
                }
            });
            return timed;
        }

        private void expire(CompletableFuture<Object> timed, TimeoutClaim claim, @Nullable ExecutionState execution) {
            if (!claim.timesOut()) {
                return;
            }
            Runnable fail = () -> {
                GraphqlErrorException error = GraphqlErrorException.newErrorException()
                        .message("The field " + typeName + "." + fieldName
                                + " did not complete within " + TimeUnit.NANOSECONDS.toMillis(nanos) + "ms.")
                        .extensions(Map.of("code", CODE))
                        .build();
                if (execution == null) {
                    timed.completeExceptionally(error);
                    return;
                }
                try (PropagatedContext.Scope ignored = execution.propagatedContext().propagate()) {
                    timed.completeExceptionally(error);
                }
            };
            Executor executor = execution == null ? null : execution.requestExecutor();
            if (executor != null) {
                try {
                    executor.execute(fail);
                    return;
                } catch (RuntimeException e) {
                    // the executor of the operation does not take it: the bounded pool of the scheduler does
                }
            }
            try {
                scheduler.blocking().execute(fail);
            } catch (RuntimeException e) {
                // no executor takes it: the field must still answer, so the timer thread completes it
                fail.run();
            }
        }

        // a stage that cannot be inspected (a minimal stage) is treated as pending
        private static boolean done(CompletionStage<?> stage) {
            try {
                return stage instanceof CompletableFuture<?> future && future.isDone();
            } catch (UnsupportedOperationException e) {
                return false;
            }
        }
    }
}
