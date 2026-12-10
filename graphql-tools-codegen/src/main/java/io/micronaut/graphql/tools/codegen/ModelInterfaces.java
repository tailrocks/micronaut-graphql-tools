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

import java.util.ArrayList;
import java.util.List;

/**
 * The check of the option {@code modelInterfaces} against the class path that the caller gives the generator. A name that resolves,
 * on that class path or in the JDK, must be an interface. A name that does not resolve is not an error: the interface may be declared
 * in the module that compiles the generated code, which the generator cannot see, so the Java or Kotlin compiler checks it.
 */
final class ModelInterfaces {

    private ModelInterfaces() {
    }

    /**
     * Reports each name that resolves to a class that is not an interface. The empty and the syntactically invalid names are reported
     * by {@link Options#validate()} and are skipped here, so no lookup is made for them.
     *
     * @param options the options
     * @param classes the lookup of the class path; it is only asked to load, never to initialize
     * @return the diagnostics, empty when every name is an interface or does not resolve
     */
    static List<Diagnostic> check(Options options, ClassLoader classes) {
        List<Diagnostic> found = new ArrayList<>();
        for (String name : options.modelInterfaces()) {
            if (name.isEmpty() || name.indexOf('.') < 1 || !JavaNames.isQualifiedName(name)) {
                continue;
            }
            Class<?> type = load(name, classes);
            if (type != null && !type.isInterface()) {
                found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, "modelInterfaces",
                        "modelInterfaces: '" + name + "' is a class, not an interface"));
            }
        }
        return found;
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
}
