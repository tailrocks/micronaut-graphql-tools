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
package io.micronaut.graphql.tools.binding.internal.client.method;

import graphql.language.Argument;
import graphql.language.BooleanValue;
import graphql.language.Directive;
import graphql.language.VariableReference;
import graphql.language.Value;
import io.micronaut.core.annotation.Internal;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The conditions under which one occurrence of a selected field is present.
 *
 * @param guards the boolean values required for the occurrence to be present
 * @param never whether the occurrence can never be present
 */
@Internal
record Presence(Set<Guard> guards, boolean never) {

    Presence {
        Objects.requireNonNull(guards, "guards");
        if (never) {
            guards = Set.of();
        } else {
            Set<Guard> copy = new LinkedHashSet<>();
            Map<String, Boolean> values = new LinkedHashMap<>();
            for (Guard guard : guards) {
                Objects.requireNonNull(guard, "guard");
                Boolean previous = values.putIfAbsent(guard.variable(), guard.value());
                if (previous != null && previous != guard.value()) {
                    never = true;
                    break;
                }
                copy.add(guard);
            }
            guards = never ? Set.of() : Collections.unmodifiableSet(copy);
        }
    }

    static Presence always() {
        return new Presence(Set.of(), false);
    }

    static Presence omitted() {
        return new Presence(Set.of(), true);
    }

    Presence and(Presence other) {
        Objects.requireNonNull(other, "other");
        if (never || other.never) {
            return omitted();
        }
        Set<Guard> combined = new LinkedHashSet<>(guards);
        combined.addAll(other.guards);
        return new Presence(combined, false);
    }

    static Presence fromDirectives(List<Directive> directives) {
        Presence presence = always();
        for (Directive directive : directives) {
            boolean include = directive.getName().equals("include");
            if (!include && !directive.getName().equals("skip")) {
                continue;
            }
            Argument argument = directive.getArgument("if");
            if (argument == null) {
                continue;
            }
            Value<?> value = argument.getValue();
            if (value instanceof BooleanValue literal) {
                if (literal.isValue() != include) {
                    return omitted();
                }
            } else if (value instanceof VariableReference variable) {
                presence = presence.and(new Presence(Set.of(new Guard(variable.getName(), include)), false));
                if (presence.never) {
                    return presence;
                }
            }
        }
        return presence;
    }

    /**
     * A required boolean value for a GraphQL variable.
     *
     * @param variable the variable name
     * @param value the required value
     */
    record Guard(String variable, boolean value) {

        Guard {
            Objects.requireNonNull(variable, "variable");
        }
    }
}
