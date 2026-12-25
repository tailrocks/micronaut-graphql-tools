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

import graphql.language.BooleanValue;
import graphql.language.Directive;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import graphql.language.Value;
import graphql.language.VariableReference;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The depth and the complexity of one operation when every spread of a fragment counts where it stands. The numbers are the
 * ones that graphql-java counts for the same operation with each spread replaced by the fields of its fragment: depth is the
 * longest chain of fields, complexity is one for each field except {@code __typename}, and what {@code @skip} or
 * {@code @include} leave out is not counted.
 *
 * <p>Each fragment definition is counted once and its result is kept for the pass, which keeps its own stack. Complexity
 * stops at {@link Integer#MAX_VALUE}. An instance is used for one operation.</p>
 */
@Internal
final class SelectionCounter {

    /** A fragment that is being counted: a cycle, which validation refuses, adds nothing instead of looping. */
    private static final Size IN_PROGRESS = new Size(0, 0);

    private final Map<String, FragmentDefinition> fragments;
    private final Map<String, Object> variables;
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
     * @param operation the selection set of the operation
     * @return its depth and complexity
     */
    Size count(SelectionSet operation) {
        push(operation, null);
        while (true) {
            Frame frame = stack[top];
            if (frame.next < frame.selections.size()) {
                visit(frame, frame.selections.get(frame.next++));
                continue;
            }
            if (top == 0) {
                return new Size(frame.depth, frame.complexity);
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
            if (children == null) {
                // __typename adds a level, but no complexity
                frame.add(1, "__typename".equals(field.getName()) ? 0 : 1);
            } else {
                push(children, field);
            }
        } else if (selection instanceof InlineFragment inline) {
            if (included(inline.getDirectives())) {
                push(inline.getSelectionSet(), inline);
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
                push(fragment.getSelectionSet(), fragment);
            }
        }
    }

    private void leave(Frame frame, Frame parent) {
        if (frame.owner instanceof Field) {
            parent.add(frame.depth + 1, 1 + (long) frame.complexity);
        } else {
            if (frame.owner instanceof FragmentDefinition fragment) {
                counted.put(fragment.getName(), new Size(frame.depth, frame.complexity));
            }
            parent.add(frame.depth, frame.complexity);
        }
    }

    private void push(SelectionSet selectionSet, @Nullable Object owner) {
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
     * @param complexity the number of fields, at most {@link Integer#MAX_VALUE}
     */
    record Size(int depth, int complexity) {
    }

    /** A selection set that is being counted. Frames are reused, one for each level of the stack. */
    private static final class Frame {
        private List<Selection> selections;
        private int next;
        private int depth;
        private int complexity;
        @Nullable
        private Object owner;

        private void add(int childDepth, long childComplexity) {
            depth = Math.max(depth, childDepth);
            complexity = (int) Math.min(complexity + childComplexity, Integer.MAX_VALUE);
        }
    }
}
