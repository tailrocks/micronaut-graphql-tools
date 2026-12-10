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
package io.micronaut.graphql.tools.codegen;

import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The check of the option {@code modelInterfaces} against the class path that the caller gives the generator. A name that resolves,
 * on that class path or in the JDK, must be an interface, and is written in source form: a nested interface given in binary form
 * ({@code Outer$Inner}) is written as {@code Outer.Inner}. A name that does not resolve is not an error and is written as it is: the
 * interface may be declared in the module that compiles the generated code, which the generator cannot see, so the Java or Kotlin
 * compiler checks it.
 */
final class ModelInterfaces {

    private ModelInterfaces() {
    }

    /**
     * Resolves each name. The empty and the syntactically invalid names are reported by {@link Options#validate()} and are passed on
     * as written, so no lookup is made for them.
     *
     * @param options   the options
     * @param classes   the lookup of the class path; it is only asked to load, never to initialize
     * @param generated the qualified names of the top-level classes that the generator writes
     * @return the names and the diagnostics
     */
    static Resolution resolve(Options options, ClassLoader classes, Set<String> generated) {
        List<String> names = new ArrayList<>();
        List<Diagnostic> found = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        for (String name : options.modelInterfaces()) {
            if (name.isEmpty() || name.indexOf('.') < 1 || !JavaNames.isQualifiedName(name)) {
                names.add(name);
                continue;
            }
            Class<?> type = load(name, classes);
            String written = type == null || type.getCanonicalName() == null ? name : type.getCanonicalName();
            if (generated.contains(written)) {
                found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, "modelInterfaces",
                        "modelInterfaces: '" + written + "' is the name of a generated type, so no model can implement it"));
            } else if (type != null && !type.isInterface()) {
                found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, "modelInterfaces",
                        "modelInterfaces: '" + written + "' is a class, not an interface"));
            }
            if (!listed.add(written)) {
                found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, "modelInterfaces",
                        "modelInterfaces: '" + written + "' is listed more than once"));
            }
            names.add(written);
        }
        return new Resolution(names, found);
    }

    /**
     * The qualified names of the top-level classes that the generator writes: the models, the inputs and the enums. A model implements
     * an interface, but it cannot implement a class, so a name of one of these fails. Interfaces and unions are not in the set: a
     * generated interface that the option lists is implemented once, with the schema's own interfaces. A nested type is named by its
     * top-level type, so its qualified name is the one of the type that holds it.
     *
     * @param ir the intermediate representation of the schema
     * @return the names
     */
    static Set<String> generatedClasses(Ir ir) {
        Set<String> generated = new HashSet<>();
        List<Names> types = new ArrayList<>();
        ir.enums().forEach(type -> types.add(type.names()));
        ir.inputs().forEach(type -> types.add(type.names()));
        ir.models().forEach(type -> types.add(type.names()));
        for (Names names : types) {
            generated.add(names.packageName() + '.' + names.simpleName().split("\\.")[0]);
        }
        return generated;
    }

    /** Loads the name, then the name of a nested class, whose binary name has a {@code $} where the source has the last dots. */
    private static Class<?> load(String name, ClassLoader classes) {
        String binary = name;
        while (true) {
            try {
                return Class.forName(binary, false, classes);
            } catch (ClassNotFoundException | LinkageError e) {
                int dot = binary.lastIndexOf('.');
                if (dot < 1) {
                    return null;
                }
                binary = binary.substring(0, dot) + '$' + binary.substring(dot + 1);
            }
        }
    }

    /**
     * The names of the option in the order of the option, each in source form when it resolves, and the diagnostics of the check.
     *
     * @param names       the names in source form, or as written when a name does not resolve
     * @param diagnostics the diagnostics: a name that resolves to a class, and a name that is listed again in another form
     */
    record Resolution(List<String> names, List<Diagnostic> diagnostics) {
    }
}
