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
package io.micronaut.graphql.tools.codegen.schema;

import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.Origin;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod.DataLoaderParameter;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.internal.DataLoaderParameters;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/** Lowers one entry of the option {@code dataLoaderParameters} to the {@code DataLoader} parameter of a contract method. */
final class DataLoaders {

    private static final Set<String> JAVA_LANG_TYPES = Set.of("Long", "Integer", "Short", "Byte", "String", "Boolean", "Double",
            "Float", "Object");

    private final Map<String, String> entries;
    private final Map<String, Names> names;
    private final Function<String, String> mappings;
    private final ErrorSink errors;
    private final Set<String> used = new HashSet<>();

    DataLoaders(Map<String, String> entries, Map<String, Names> names, Function<String, String> mappings, ErrorSink errors) {
        this.entries = entries;
        this.names = names;
        this.mappings = mappings;
        this.errors = errors;
    }

    /**
     * Lowers the entry of a field, if it has one.
     *
     * @param owner the SDL name of the owning type
     * @param field the field
     * @return the parameter, or an empty list for no entry or after an error
     */
    List<DataLoaderParameter> lower(String owner, Field field) {
        String key = owner + "." + field.sdlName();
        String entry = entries.get(key);
        if (entry == null) {
            return List.of();
        }
        used.add(key);
        DataLoaderParameters parsed = DataLoaderParameters.parse(entry);
        String option = "dataLoaderParameters." + key;
        TypeRef loaderKey = type(option, key, field, parsed.key());
        TypeRef loaderValue = type(option, key, field, parsed.value());
        if (field.arguments().stream().anyMatch(it -> it.name().equals(parsed.name()))) {
            errors.error(Diagnostic.INVALID_OPTION_VALUE, "The option " + option + " names the loader '" + parsed.name()
                    + "', which is also an argument of the field (" + field.origin() + "), so the parameter would be declared twice.",
                    field.origin());
        }
        return loaderKey == null || loaderValue == null ? List.of() : List.of(new DataLoaderParameter(parsed.name(), loaderKey, loaderValue));
    }

    /**
     * The errors for the entries that no contract method used.
     *
     * @return the diagnostics, in key order
     */
    List<Diagnostic> unused() {
        return new TreeSet<>(entries.keySet()).stream().filter(key -> !used.contains(key))
                .map(key -> new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.INVALID_OPTION_VALUE,
                        "The option dataLoaderParameters." + key + " selects '" + key + "', which is no method of a resolver contract."
                        + " Name a root field, or a field of an object type that resolverFields selects.", "dataLoaderParameters." + key, null))
                .toList();
    }

    private TypeRef type(String option, String key, Field field, String name) {
        if (name.indexOf('.') > 0) {
            return new TypeRef.Mapped(name, false);
        }
        String mapped = mappings.apply(name);
        Names generated = names.get(name);
        if (mapped != null) {
            return new TypeRef.Mapped(mapped, false);
        } else if (generated != null) {
            return new TypeRef.Reference(generated, false);
        } else if (JAVA_LANG_TYPES.contains(name)) {
            return new TypeRef.Mapped("java.lang." + name, false);
        }
        errors.error(Diagnostic.INVALID_OPTION_VALUE, "The option " + option + " names the type '" + name + "' for the field '" + key + "' ("
                + field.origin() + "), which is neither a qualified class name, a type of the schema (a generated one or one that typeMappings maps"
                + " to a class), nor a java.lang class such as Long.", field.origin());
        return null;
    }

    /** Reports an error with the origin of a field. */
    @FunctionalInterface
    interface ErrorSink {
        void error(String code, String message, Origin origin);
    }
}
