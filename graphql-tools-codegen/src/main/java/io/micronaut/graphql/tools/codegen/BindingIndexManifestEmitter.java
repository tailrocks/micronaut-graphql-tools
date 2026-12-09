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

import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Argument;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.EnumType;
import io.micronaut.graphql.tools.codegen.ir.EnumValue;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.ResolverContract;
import io.micronaut.graphql.tools.codegen.ir.ScalarType;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.Wrapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Writes the optional expected projection of the generated binding candidates. */
final class BindingIndexManifestEmitter {

    static final String FORMAT = "# graphql-binding-index-candidates 1";
    private static final String PATH = "META-INF/micronaut-graphql-tools/binding-index/";

    private BindingIndexManifestEmitter() {
    }

    static GeneratedFile emit(Ir ir, String schemaSha256, String resolverPackage) {
        List<String> lines = new ArrayList<>();
        for (ResolverContract contract : ir.contracts()) {
            for (ContractMethod method : contract.methods()) {
                if (method.wrapper().shape() != Wrapper.Shape.SUSPEND) {
                    add(lines, method.coordinate().toString(), contract.operation() == null ? "resolver" : "root",
                            className(contract.names()) + "#" + method.name(), resolverPlan(contract, method),
                            method.origin().toString());
                }
            }
        }
        for (ModelType model : ir.models()) {
            addProperties(lines, model.names(), model.fields());
        }
        for (AbstractType abstractType : ir.abstractTypes()) {
            addProperties(lines, abstractType.names(), abstractType.fields());
        }
        for (InputType input : ir.inputs()) {
            add(lines, input.names().sdlName(), "input", className(input.names()),
                    input.fields().stream().map(it -> it.name()).collect(Collectors.joining(",")), input.origin().toString());
        }
        for (EnumType enumeration : ir.enums()) {
            String values = enumeration.values().stream().sorted(Comparator.comparing(EnumValue::sdlName))
                    .map(it -> it.sdlName() + "=" + it.name())
                    .collect(Collectors.joining(","));
            add(lines, enumeration.names().sdlName(), "enum", className(enumeration.names()), values,
                    enumeration.origin().toString());
        }
        for (AbstractType abstractType : ir.abstractTypes()) {
            String kind = switch (abstractType.kind()) {
                case INTERFACE -> "interface";
                case UNION -> "union";
                case OBJECT -> "object-interface";
            };
            String members = abstractType.members().stream().sorted(Comparator.comparing(Names::sdlName))
                    .map(it -> it.sdlName() + "=" + className(it)).collect(Collectors.joining(","));
            add(lines, abstractType.names().sdlName(), kind, className(abstractType.names()), members,
                    abstractType.origin().toString());
        }
        for (ScalarType scalar : ir.scalars()) {
            add(lines, scalar.names().sdlName(), "scalar-assumption",
                    JavaTypes.className(scalar.className()).reflectionName(), "runtime-authoritative",
                    scalar.origin().toString());
        }
        lines.sort(Comparator.naturalOrder());

        List<String> output = new ArrayList<>(lines.size() + 3);
        output.add(FORMAT);
        output.add("# schema-sha256: " + schemaSha256);
        output.add("# subject -> kind ; candidate ; plan ; source");
        output.addAll(lines);
        return new GeneratedFile(PATH + resolverPackage.replace('.', '/') + "/binding-index.expected",
                String.join("\n", output) + "\n");
    }

    private static void addProperties(List<String> lines, Names owner, List<Field> fields) {
        for (Field field : fields) {
            if (field.arguments().isEmpty()) {
                add(lines, owner.sdlName() + "." + field.sdlName(), "property",
                        className(owner) + "#" + field.name(), "trivial=true", field.origin().toString());
            }
        }
    }

    private static String resolverPlan(ResolverContract contract, ContractMethod method) {
        List<String> slots = new ArrayList<>();
        if (contract.source() != null) {
            slots.add("SOURCE");
        }
        for (Argument argument : method.arguments()) {
            slots.add("ARGUMENT:" + argument.sdlName());
        }
        if (method.environment()) {
            slots.add("ENVIRONMENT");
        }
        return String.join(",", slots);
    }

    private static String className(Names names) {
        return JavaTypes.className(names).reflectionName();
    }

    private static void add(List<String> lines, String subject, String kind, String candidate, String plan, String source) {
        lines.add(part(subject) + " -> " + part(kind) + " ; " + part(candidate) + " ; " + part(plan) + " ; " + part(source));
    }

    /** Uses the same ASCII escaping and column separators as the binding-manifest renderer. */
    private static String part(String value) {
        if (value.contains(" -> ") || value.contains(" ; ")) {
            throw new IllegalStateException("Cannot write the generated binding candidate manifest: \"" + value
                    + "\" contains a manifest separator.");
        }
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character >= 0x20 && character <= 0x7e && character != '\\') {
                result.append(character);
            } else {
                result.append("\\u").append(String.format(Locale.ROOT, "%04x", (int) character));
            }
        }
        return result.toString();
    }
}
