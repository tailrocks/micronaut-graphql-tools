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
package io.micronaut.graphql.tools.internal.protection;

import graphql.GraphQLContext;
import graphql.analysis.FieldComplexityCalculator;
import graphql.analysis.FieldComplexityEnvironment;
import graphql.execution.CoercedVariables;
import graphql.execution.ValuesResolver;
import graphql.introspection.Introspection;
import graphql.language.BooleanValue;
import graphql.language.Directive;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import graphql.language.TypeName;
import graphql.language.Value;
import graphql.language.VariableReference;
import graphql.schema.GraphQLCompositeType;
import graphql.schema.GraphQLFieldDefinition;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLTypeUtil;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The depth and the complexity of one operation when every spread of a fragment counts where it stands. The numbers are the
 * ones that graphql-java counts for the same operation with each spread replaced by the fields of its fragment: depth is the
 * longest chain of fields, complexity is one for each field except {@code __typename}, and what {@code @skip} or
 * {@code @include} leave out is not counted.
 *
 * <p>Each fragment definition is counted once and its result is kept for the pass, which keeps its own stack. Complexity
 * stops at {@link Integer#MAX_VALUE}. An instance is used for one operation.</p>
 *
 * <p>Without a {@link FieldComplexityCalculator} only the document is read. With one, the field definitions are looked up and
 * the arguments are coerced as graphql-java's traverser does it, and the calculator runs once for each field of the operation
 * and of each fragment definition: the parent environment of a field in a fragment is the one of the first spread. A
 * calculator that throws, or an argument that cannot be coerced, ends the weighting but not the depth.</p>
 */
@Internal
final class SelectionCounter {

    /** A fragment that is being counted: a cycle, which validation refuses, adds nothing instead of looping. */
    private static final Size IN_PROGRESS = new Size(0, 0, null);

    private final Map<String, FragmentDefinition> fragments;
    private final Map<String, Object> variables;
    @Nullable
    private FieldComplexityCalculator calculator;
    @Nullable
    private GraphQLSchema schema;
    @Nullable
    private RuntimeException weighing;
    @Nullable
    private Map<String, Size> counted;
    private Frame[] stack = new Frame[8];
    private int top = -1;

    /**
     * @param fragments the fragment definitions of the document, by name
     * @param variables the coerced variables of the operation
     */
    SelectionCounter(Map<String, FragmentDefinition> fragments, Map<String, Object> variables) {
        this.fragments = fragments;
        this.variables = variables;
    }

    /**
     * Weighs the complexity with an application's calculator instead of one point for each field.
     *
     * @param fieldCalculator the calculator
     * @param graphQLSchema   the schema of the operation
     * @return this counter
     */
    SelectionCounter weighedBy(FieldComplexityCalculator fieldCalculator, GraphQLSchema graphQLSchema) {
        this.calculator = fieldCalculator;
        this.schema = graphQLSchema;
        return this;
    }

    /**
     * @param operation the selection set of the operation
     * @return its depth and complexity
     */
    Size count(SelectionSet operation) {
        return count(operation, null);
    }

    /**
     * @param operation the selection set of the operation
     * @param rootType  the type that the operation selects from, needed with a calculator only
     * @return its depth and complexity
     */
    Size count(SelectionSet operation, @Nullable GraphQLCompositeType rootType) {
        push(operation, null, rootType, null);
        while (true) {
            Frame frame = stack[top];
            if (frame.next < frame.selections.size()) {
                visit(frame, frame.selections.get(frame.next++));
                continue;
            }
            if (top == 0) {
                return new Size(frame.depth, frame.complexity, weighing);
            }
            leave(frame, stack[--top]);
        }
    }

    private void visit(Frame frame, Selection<?> selection) {
        if (selection instanceof Field field) {
            if (!included(field.getDirectives())) {
                return;
            }
            SelectionSet children = field.getSelectionSet();
            // __typename adds a level, but no complexity
            boolean typename = "__typename".equals(field.getName());
            GraphQLCompositeType type = null;
            FieldComplexityEnvironment environment = null;
            if (calculator != null && !typename) {
                try {
                    GraphQLFieldDefinition definition = Introspection.getFieldDef(schema, frame.type, field.getName());
                    environment = new FieldComplexityEnvironment(field, definition, frame.type,
                            ValuesResolver.getArgumentValues(schema.getCodeRegistry(), definition.getArguments(), field.getArguments(),
                                    CoercedVariables.of(variables), GraphQLContext.getDefault(), Locale.getDefault()),
                            frame.environment);
                    if (GraphQLTypeUtil.unwrapAll(definition.getType()) instanceof GraphQLCompositeType composite) {
                        type = composite;
                    }
                } catch (RuntimeException e) {
                    unweighed(e);
                }
            }
            if (children == null) {
                frame.add(1, typename ? 0 : cost(environment, 0));
            } else {
                push(children, field, type, environment);
            }
        } else if (selection instanceof InlineFragment inline) {
            if (included(inline.getDirectives())) {
                push(inline.getSelectionSet(), inline, typeOf(inline.getTypeCondition(), frame.type), frame.environment);
            }
        } else if (selection instanceof FragmentSpread spread && included(spread.getDirectives())) {
            if (counted == null) {
                counted = new HashMap<>();
            }
            Size size = counted.get(spread.getName());
            if (size != null) {
                frame.add(size.depth, size.complexity);
                return;
            }
            FragmentDefinition fragment = fragments.get(spread.getName());
            if (fragment != null && included(fragment.getDirectives())) {
                counted.put(spread.getName(), IN_PROGRESS);
                push(fragment.getSelectionSet(), fragment, typeOf(fragment.getTypeCondition(), frame.type), frame.environment);
            }
        }
    }

    private void leave(Frame frame, Frame parent) {
        if (frame.owner instanceof Field) {
            parent.add(frame.depth + 1, cost(frame.environment, frame.complexity));
        } else {
            if (frame.owner instanceof FragmentDefinition fragment) {
                counted.put(fragment.getName(), new Size(frame.depth, frame.complexity, null));
            }
            parent.add(frame.depth, frame.complexity);
        }
    }

    /** The complexity of a field over its children; a sum that reached the largest value stays there. */
    private int cost(@Nullable FieldComplexityEnvironment environment, int children) {
        if (children == Integer.MAX_VALUE) {
            return children;
        }
        if (calculator != null && environment != null) {
            try {
                return Math.max(0, calculator.calculate(environment, children));
            } catch (RuntimeException e) {
                unweighed(e);
            }
        }
        return 1 + children;
    }

    private void unweighed(RuntimeException e) {
        weighing = e;
        calculator = null;
    }

    @Nullable
    private GraphQLCompositeType typeOf(@Nullable TypeName condition, @Nullable GraphQLCompositeType parent) {
        return calculator == null || condition == null ? parent : (GraphQLCompositeType) schema.getType(condition.getName());
    }

    private void push(SelectionSet selectionSet, @Nullable Object owner, @Nullable GraphQLCompositeType type,
                      @Nullable FieldComplexityEnvironment environment) {
        if (++top == stack.length) {
            stack = Arrays.copyOf(stack, stack.length * 2);
        }
        Frame frame = stack[top];
        if (frame == null) {
            frame = new Frame();
            stack[top] = frame;
        }
        frame.selections = selectionSet.getSelections();
        frame.next = 0;
        frame.depth = 0;
        frame.complexity = 0;
        frame.owner = owner;
        frame.type = type;
        frame.environment = environment;
    }

    /** As graphql-java decides it while it measures: {@code @skip} first, then {@code @include}. */
    private boolean included(List<Directive> directives) {
        if (directives.isEmpty()) {
            return true;
        }
        return !condition(directives, "skip", false) && condition(directives, "include", true);
    }

    private boolean condition(List<Directive> directives, String name, boolean absent) {
        for (Directive directive : directives) {
            if (name.equals(directive.getName())) {
                Value<?> value = directive.getArgument("if").getValue();
                if (value instanceof BooleanValue literal) {
                    return literal.isValue();
                }
                // a null variable throws, as it does in graphql-java's measurement: the operation cannot be measured
                return (Boolean) variables.get(((VariableReference) value).getName());
            }
        }
        return absent;
    }

    /**
     * @param depth      the longest chain of fields
     * @param complexity the number of fields, or their weight, at most {@link Integer#MAX_VALUE}
     * @param failure    why the weights could not be computed, so that {@code complexity} says nothing, or {@code null}
     */
    record Size(int depth, int complexity, @Nullable RuntimeException failure) {
    }

    /** A selection set that is being counted. Frames are reused, one for each level of the stack. */
    private static final class Frame {
        private List<Selection> selections;
        private int next;
        private int depth;
        private int complexity;
        @Nullable
        private Object owner;
        /** The type that the selections are on, and the environment of the field above them; with a calculator only. */
        @Nullable
        private GraphQLCompositeType type;
        @Nullable
        private FieldComplexityEnvironment environment;

        private void add(int childDepth, long childComplexity) {
            depth = Math.max(depth, childDepth);
            complexity = (int) Math.min(complexity + childComplexity, Integer.MAX_VALUE);
        }
    }
}
