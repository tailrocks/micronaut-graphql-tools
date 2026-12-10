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
import io.micronaut.graphql.tools.codegen.internal.BeanAccessors;
import io.micronaut.graphql.tools.codegen.internal.KotlinJvmTypes;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputField;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;
import io.micronaut.graphql.tools.codegen.ir.shared.ResultShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reports the fields of a generated server type whose bean members would not compile: two fields with one accessor, an accessor that
 * `java.lang.Object` already has, and a Java bean input whose creator parameter would be a keyword. A Java type has bean accessors
 * with the style `BEAN`; every Kotlin and Groovy type reads its properties through JVM accessors, which each language names and
 * overloads by its own rules.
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
            Map<String, AbstractType> abstractsByName = new HashMap<>();
            abstractTypes.forEach(type -> abstractsByName.put(type.names().qualifiedName(), type));
            for (ModelType type : models) {
                check.accessors(type.names(), properties(type.fields())
                        .map(field -> check.property(field, check.groovyWritesGetter(field, type.implemented(), abstractsByName)))
                        .toList(), type.origin());
            }
            // the emitter writes the getters of an interface itself, in every language
            abstractTypes.forEach(type -> check.accessors(type.names(),
                    properties(type.fields()).map(field -> check.property(field, true)).toList(), type.origin()));
        }
        if (!java || options.inputStyle() == InputStyle.BEAN) {
            for (InputType type : inputs) {
                check.accessors(type.names(), type.fields().stream().map(check::property).toList(), type.origin());
            }
        }
        if (java && options.inputStyle() == InputStyle.BEAN) {
            inputs.forEach(type -> type.fields().forEach(field -> check.creatorParameter(type.names().sdlName(), field)));
        }
    }

    // a field with arguments belongs to a resolver contract, not to the type
    private static Stream<Field> properties(List<Field> fields) {
        return fields.stream().filter(field -> field.arguments().isEmpty());
    }

    private boolean groovyWritesGetter(Field field, List<Names> implemented, Map<String, AbstractType> abstractsByName) {
        List<AppliedDirective> directives = new ArrayList<>(field.directives());
        directives.addAll(BeanAccessors.interfaceDirectives(field.name(), implemented, abstractsByName));
        return BeanAccessors.groovyWritesGetter(directives, options);
    }

    private Property property(Field field, boolean explicitGetter) {
        String jvmType = field.result() == ResultShape.VALUE ? "graphql.execution.DataFetcherResult"
                : KotlinJvmTypes.jvmType(field.type());
        return property(field.sdlName(), field.name(), jvmType, explicitGetter);
    }

    private Property property(InputField field) {
        String jvmType = field.omission() ? "io.micronaut.graphql.tools.input.ArgumentValue" : KotlinJvmTypes.jvmType(field.type());
        return property(field.sdlName(), field.name(), jvmType, BeanAccessors.groovyWritesGetter(field.directives(), options));
    }

    private Property property(String sdlName, String identifier, String jvmType, boolean explicitGetter) {
        String written = "get" + BeanAccessors.suffix(identifier);
        List<String> getters = switch (options.language()) {
            case JAVA -> List.of(written);
            // Kotlin keeps a name such as isOpen as the name of its getter
            case KOTLIN -> List.of(identifier.length() > 2 && identifier.startsWith("is")
                    && !Character.isLowerCase(identifier.charAt(2)) ? identifier : written);
            // Groovy writes a getter for the property too, and a guarded property takes the name that the written getter makes
            case GROOVY -> explicitGetter
                    ? Stream.of(written, "get" + BeanAccessors.groovySuffix(BeanAccessors.propertyOfGetter(identifier))).distinct().toList()
                    : List.of("get" + BeanAccessors.groovySuffix(identifier));
        };
        // Kotlin overloads on the return type of the JVM signature, Java and Groovy sources cannot
        return new Property(sdlName, identifier, getters.stream()
                .map(getter -> new Accessor(getter, options.language() == Language.KOTLIN ? jvmType : "")).toList());
    }

    private void accessors(Names owner, List<Property> properties, Origin origin) {
        Map<Accessor, Property> seen = new HashMap<>();
        for (Property property : properties) {
            String key = owner.sdlName() + "." + property.sdlName();
            for (Accessor accessor : property.accessors()) {
                // Kotlin overloads Object.getClass; in Groovy the property of such a field is the keyword class, which is reported
                if (accessor.name().equals("getClass") && options.language() != Language.KOTLIN) {
                    if (options.language() == Language.JAVA) {
                        error(Diagnostic.OBJECT_METHOD_NAME, "The field '" + key + "' (" + origin + ") generates the accessor getClass,"
                                + " which clashes with a method of java.lang.Object. " + Lowering.RENAME_ADVICE + key + ".", origin);
                    }
                    continue;
                }
                Property first = seen.putIfAbsent(accessor, property);
                // two equal identifiers are the collision of identifierMappings, which is reported on its own
                if (first != null && !first.identifier().equals(property.identifier())) {
                    error(Diagnostic.NAME_COLLISION, "The fields '" + first.sdlName() + "' and '" + property.sdlName() + "' of '"
                            + owner.sdlName() + "' (" + origin + ") both generate the accessor " + accessor.name() + ". "
                            + Lowering.RENAME_ADVICE + key + ".", origin);
                    break;
                }
            }
        }
    }

    // the creator parameter of a Java bean input is named like the property of the getter
    private void creatorParameter(String owner, InputField field) {
        String identifier = field.name();
        String property = BeanAccessors.propertyOfGetter(identifier);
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

    private record Property(String sdlName, String identifier, List<Accessor> accessors) {
    }

    private record Accessor(String name, String jvmType) {
    }
}
