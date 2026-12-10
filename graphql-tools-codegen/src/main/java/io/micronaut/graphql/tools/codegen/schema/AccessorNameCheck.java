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
import io.micronaut.graphql.tools.codegen.InputStyle;
import io.micronaut.graphql.tools.codegen.Language;
import io.micronaut.graphql.tools.codegen.ModelStyle;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.Origin;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputField;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reports the fields of a generated server type whose bean members would not compile: two fields with one accessor, an accessor that
 * `java.lang.Object` already has, and a Java bean input whose creator parameter would be a keyword. A Java type has bean accessors
 * with the style `BEAN`; every Kotlin and Groovy type reads its properties through JVM accessors.
 */
final class AccessorNameCheck {

    private final Options options;
    private final List<Diagnostic> diagnostics;

    private AccessorNameCheck(Options options, List<Diagnostic> diagnostics) {
        this.options = options;
        this.diagnostics = diagnostics;
    }

    static void check(Options options, List<InputType> inputs, List<ModelType> models, List<AbstractType> abstractTypes,
                      List<Diagnostic> diagnostics) {
        AccessorNameCheck check = new AccessorNameCheck(options, diagnostics);
        boolean java = options.language() == Language.JAVA;
        if (!java || options.modelStyle() == ModelStyle.BEAN) {
            models.forEach(type -> check.properties(type.names(), type.fields(), type.origin()));
            abstractTypes.forEach(type -> check.properties(type.names(), type.fields(), type.origin()));
        }
        if (!java || options.inputStyle() == InputStyle.BEAN) {
            for (InputType type : inputs) {
                check.accessors(type.names().sdlName(), type.fields().stream().map(InputField::sdlName).toList(),
                        type.fields().stream().map(InputField::name).toList(), type.origin());
            }
        }
        if (java && options.inputStyle() == InputStyle.BEAN) {
            inputs.forEach(type -> type.fields().forEach(field -> check.creatorParameter(type.names().sdlName(), field)));
        }
    }

    // a field with arguments belongs to a resolver contract, not to the type
    private void properties(Names owner, List<Field> fields, Origin origin) {
        List<Field> properties = fields.stream().filter(field -> field.arguments().isEmpty()).toList();
        accessors(owner.sdlName(), properties.stream().map(Field::sdlName).toList(), properties.stream().map(Field::name).toList(),
                origin);
    }

    private void accessors(String owner, List<String> sdlNames, List<String> identifiers, Origin origin) {
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < identifiers.size(); i++) {
            String identifier = identifiers.get(i);
            String accessor = accessorName(identifier);
            String key = owner + "." + sdlNames.get(i);
            if (accessor.equals("getClass")) {
                // in Groovy the property of such a field is the keyword class, which is already reported
                if (options.language() != Language.GROOVY) {
                    error(Diagnostic.OBJECT_METHOD_NAME, "The field '" + key + "' (" + origin + ") generates the accessor getClass,"
                            + " which clashes with a method of java.lang.Object. " + Lowering.RENAME_ADVICE + key + ".", origin);
                }
                continue;
            }
            Integer first = seen.putIfAbsent(accessor, i);
            // two equal identifiers are the collision of identifierMappings, which is reported on its own
            if (first != null && !identifiers.get(first).equals(identifier)) {
                error(Diagnostic.NAME_COLLISION, "The fields '" + sdlNames.get(first) + "' and '" + sdlNames.get(i) + "' of '" + owner
                        + "' (" + origin + ") both generate the accessor " + accessor + ". " + Lowering.RENAME_ADVICE + key + ".",
                        origin);
            }
        }
    }

    // Kotlin keeps a name such as isOpen as the name of its getter
    private String accessorName(String identifier) {
        if (options.language() == Language.KOTLIN && identifier.length() > 2 && identifier.startsWith("is")
                && !Character.isLowerCase(identifier.charAt(2))) {
            return identifier;
        }
        return "get" + Character.toUpperCase(identifier.charAt(0)) + identifier.substring(1);
    }

    // the creator parameter of a Java bean input is named like the property of the getter, which starts with a lower-case letter
    private void creatorParameter(String owner, InputField field) {
        String identifier = field.name();
        String property = Character.toLowerCase(identifier.charAt(0)) + identifier.substring(1);
        // the field Class is reported for its accessor
        if (!property.equals(identifier) && !property.equals("class") && ReservedNames.languageOf(Language.JAVA, property) != null) {
            String key = owner + "." + field.sdlName();
            error(Diagnostic.RESERVED_NAME, "The field '" + key + "' (" + field.origin() + ") is generated as " + identifier
                    + ", whose Java property name " + property + " is a keyword. Choose another identifier with the option"
                    + " identifierMappings." + key + ".", field.origin());
        }
    }

    private void error(String code, String message, Origin origin) {
        diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, code, message, null, origin));
    }
}
