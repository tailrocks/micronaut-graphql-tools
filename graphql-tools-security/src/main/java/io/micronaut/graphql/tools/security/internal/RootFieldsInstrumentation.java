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
package io.micronaut.graphql.tools.security.internal;

import graphql.ExecutionResult;
import graphql.execution.ExecutionContext;
import graphql.execution.instrumentation.InstrumentationContext;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimpleInstrumentationContext;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationExecuteOperationParameters;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.OperationDefinition;
import graphql.language.SelectionSet;
import graphql.language.TypeName;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLFieldsContainer;
import graphql.schema.GraphQLInterfaceType;
import graphql.schema.GraphQLNamedType;
import graphql.schema.GraphQLObjectType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLTypeUtil;
import graphql.schema.GraphQLUnionType;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.security.GraphQLSecurity;
import io.micronaut.graphql.tools.security.GraphQLRootFieldsHook;
import jakarta.inject.Singleton;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Calls the {@link GraphQLRootFieldsHook} beans for each operation, after the document is parsed and validated and before the
 * first field is fetched. A bean exists only when the application has a hook, so the executions of an application without one
 * have no extra instrumentation.
 *
 * <p>A field of the query type that a client selects below another field is resolved as a root field, so the hooks see it too:
 * among the root fields of a query, and in a call of its own for a mutation or a subscription.</p>
 */
@Internal
@Singleton
@Requires(beans = GraphQLRootFieldsHook.class)
@Requires(property = GraphQLSecurity.PREFIX + ".enabled", value = "true", defaultValue = "true")
final class RootFieldsInstrumentation extends SimplePerformantInstrumentation {

    private final GraphQLRootFieldsHook[] hooks;
    // whether a field of a schema can lead to the query type, decided once for each schema
    private final Map<GraphQLSchema, Boolean> schemas = new WeakHashMap<>();
    private final ReentrantLock lock = new ReentrantLock();

    RootFieldsInstrumentation(List<GraphQLRootFieldsHook> hooks) {
        this.hooks = hooks.toArray(new GraphQLRootFieldsHook[0]);
    }

    @Override
    public InstrumentationContext<ExecutionResult> beginExecuteOperation(InstrumentationExecuteOperationParameters parameters,
                                                                         InstrumentationState state) {
        ExecutionContext execution = parameters.getExecutionContext();
        OperationDefinition.Operation operation = execution.getOperationDefinition().getOperation();
        Set<String> rootFields = new LinkedHashSet<>();
        // the fields of the query type below a field are query fields: they join the root fields of a query
        Set<String> nested = operation == OperationDefinition.Operation.QUERY ? rootFields : new LinkedHashSet<>();
        collect(execution, leadsToQueryType(execution.getGraphQLSchema()), rootFields, nested);
        call(operation, rootFields, execution);
        if (nested != rootFields && !nested.isEmpty()) {
            call(OperationDefinition.Operation.QUERY, nested, execution);
        }
        return SimpleInstrumentationContext.noOp();
    }

    private void call(OperationDefinition.Operation operation, Set<String> names, ExecutionContext execution) {
        List<String> fields = List.copyOf(names);
        for (GraphQLRootFieldsHook hook : hooks) {
            hook.onRootFields(operation, fields, execution.getGraphQLContext());
        }
    }

    private boolean leadsToQueryType(GraphQLSchema schema) {
        lock.lock();
        try {
            return schemas.computeIfAbsent(schema, RootFieldsInstrumentation::hasFieldOfQueryType);
        } finally {
            lock.unlock();
        }
    }

    private static boolean hasFieldOfQueryType(GraphQLSchema schema) {
        GraphQLObjectType query = schema.getQueryType();
        return schema.getAllTypesAsList().stream()
                .filter(type -> type instanceof GraphQLFieldsContainer && !type.getName().startsWith("__"))
                .flatMap(type -> ((GraphQLFieldsContainer) type).getFieldDefinitions().stream())
                .anyMatch(field -> canBeQuery(query, GraphQLTypeUtil.unwrapAll(field.getType())));
    }

    // whether an object of the query type can be the value where this type is declared
    private static boolean canBeQuery(GraphQLObjectType query, GraphQLNamedType type) {
        String name = query.getName();
        if (type instanceof GraphQLUnionType union) {
            return union.getTypes().stream().anyMatch(it -> it.getName().equals(name));
        }
        if (type instanceof GraphQLInterfaceType) {
            return query.getInterfaces().stream().anyMatch(it -> it.getName().equals(type.getName()));
        }
        return type.getName().equals(name);
    }

    // Walks the document depth first, in document order, with a stack of its own. A fragment is entered once for each kind of
    // place, so the cost is linear in the size of the document, however often its fragments are spread.
    private static void collect(ExecutionContext execution, boolean below, Set<String> rootFields, Set<String> nested) {
        GraphQLSchema schema = execution.getGraphQLSchema();
        GraphQLObjectType query = schema.getQueryType();
        Deque<Level> levels = new ArrayDeque<>();
        Set<Entered> entered = new HashSet<>();
        OperationDefinition operation = execution.getOperationDefinition();
        levels.push(Level.of(operation.getSelectionSet(), below ? rootType(schema, operation) : null, true, false));
        while (!levels.isEmpty()) {
            Level level = levels.peek();
            if (!level.selections().hasNext()) {
                levels.pop();
                continue;
            }
            Object selection = level.selections().next();
            if (selection instanceof Field field) {
                if (level.root()) {
                    rootFields.add(field.getName());
                } else if (level.onQuery() && !"__typename".equals(field.getName())) {
                    nested.add(field.getName());
                }
                if (field.getSelectionSet() != null && level.type() instanceof GraphQLFieldsContainer container) {
                    GraphQLFieldDefinition definition = container.getFieldDefinition(field.getName());
                    if (definition != null) {
                        GraphQLNamedType type = GraphQLTypeUtil.unwrapAll(definition.getType());
                        levels.push(Level.of(field.getSelectionSet(), type, false, canBeQuery(query, type)));
                    }
                }
            } else if (selection instanceof InlineFragment fragment) {
                levels.push(within(level, fragment.getTypeCondition(), fragment.getSelectionSet(), schema));
            } else if (selection instanceof FragmentSpread spread) {
                FragmentDefinition fragment = execution.getFragmentsByName().get(spread.getName());
                if (fragment != null) {
                    Level inside = within(level, fragment.getTypeCondition(), fragment.getSelectionSet(), schema);
                    if (entered.add(new Entered(spread.getName(), inside.root(), inside.onQuery()))) {
                        levels.push(inside);
                    }
                }
            }
        }
    }

    // the selections of a fragment: its type condition can rule out the query type, never bring it back
    private static Level within(Level level, @Nullable TypeName condition, SelectionSet selections, GraphQLSchema schema) {
        if (condition == null || level.type() == null) {
            return Level.of(selections, level.type(), level.root(), level.onQuery());
        }
        GraphQLNamedType type = (GraphQLNamedType) schema.getType(condition.getName());
        return Level.of(selections, type, level.root(), level.onQuery() && canBeQuery(schema.getQueryType(), type));
    }

    private static GraphQLObjectType rootType(GraphQLSchema schema, OperationDefinition operation) {
        return switch (operation.getOperation()) {
            case QUERY -> schema.getQueryType();
            case MUTATION -> schema.getMutationType();
            case SUBSCRIPTION -> schema.getSubscriptionType();
        };
    }

    /**
     * One selection set of the walk.
     *
     * @param selections the selections that are still to be read
     * @param type       the type that declares them, or {@code null} when nothing below a field is read
     * @param root       whether they are root fields of the operation
     * @param onQuery    whether they can be selected on an object of the query type
     */
    private record Level(Iterator<?> selections, @Nullable GraphQLNamedType type, boolean root, boolean onQuery) {

        static Level of(SelectionSet selections, @Nullable GraphQLNamedType type, boolean root, boolean onQuery) {
            return new Level(selections.getSelections().iterator(), type, root, onQuery);
        }
    }

    private record Entered(String fragment, boolean root, boolean onQuery) {
    }

}
