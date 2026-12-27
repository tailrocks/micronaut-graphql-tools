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
import io.micronaut.graphql.tools.codegen.InterfaceAccessors;
import io.micronaut.graphql.tools.codegen.internal.GroovyProperties;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reports the fields of a generated server type whose bean members would not compile: two fields with one accessor, an accessor that
 * `java.lang.Object` already has, and a Java bean input whose creator parameter would be a keyword. A Java type has bean accessors
 * with the style `BEAN`, and a Java interface has them when its accessors are getters (see `BeanAccessors.getterInterface`). Every
 * Kotlin type reads its properties through JVM accessors, which Kotlin names and overloads by its own rules. Groovy has no accessor
 * check, only the one of the properties of a model: the emitter writes a guarded field, and a field that an interface declares with a
 * getter that Groovy would spell differently, under the property of its explicit getter.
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
        if (options.language() != Language.KOTLIN) {
            check.implementedInterfaces(abstractTypes);
        }
        // Groovy accessors are not checked: whether Groovy skips an accessor that the class declares is not verified, and a failure
        // of the generation must be certain. The properties of a model are: the emitter renames a guarded field and an interface-implementing
        // one, and two fields of one property do not compile.
        if (options.language() == Language.GROOVY) {
            Map<String, AbstractType> abstractsByName = new HashMap<>();
            abstractTypes.forEach(type -> abstractsByName.put(type.names().qualifiedName(), type));
            models.forEach(type -> check.groovyProperties(type, abstractsByName));
            inputs.forEach(type -> type.fields().forEach(field -> check.groovyMember(type.names(), field.sdlName(), field.name(),
                    field.name(), field.origin())));
            abstractTypes.forEach(type -> properties(type.fields()).forEach(field -> check.groovyMember(type.names(), field.sdlName(),
                    field.name(), declaredByInterface(field.name()), field.origin())));
            return;
        }
        boolean java = options.language() == Language.JAVA;
        if (!java || options.modelStyle() == ModelStyle.BEAN) {
            for (ModelType type : models) {
                check.accessors(type.names(), properties(type.fields()).map(check::property).toList(), type.origin());
            }
        }
        // the emitter writes the getters of an interface itself, in Kotlin and in a Java bean style; a Java interface with fluent
        // accessors declares name() and Name(), which do not clash, and is not checked
        abstractTypes.stream().filter(type -> !java || BeanAccessors.getterInterface(type, options)).forEach(type ->
                check.accessors(type.names(), properties(type.fields()).map(check::property).toList(), type.origin()));
        if (!java || options.inputStyle() == InputStyle.BEAN) {
            for (InputType type : inputs) {
                check.accessors(type.names(), type.fields().stream().map(check::property).toList(), type.origin());
            }
        }
        if (java && options.inputStyle() == InputStyle.BEAN) {
            inputs.forEach(type -> type.fields().forEach(field -> check.creatorParameter(type.names().sdlName(), field)));
        }
    }

    // an object type that interfaceAccessors gives other accessors than the SDL interface that it implements would leave a hand-written
    // implementation to declare both, so the generation says so instead of writing it
    private void implementedInterfaces(List<AbstractType> abstractTypes) {
        if (options.interfaceAccessors() == InterfaceAccessors.FOLLOW_MODEL_STYLE) {
            return;
        }
        Map<String, AbstractType> abstractsByName = new HashMap<>();
        abstractTypes.forEach(type -> abstractsByName.put(type.names().qualifiedName(), type));
        for (AbstractType type : abstractTypes) {
            if (type.kind() != AbstractType.Kind.OBJECT) {
                continue;
            }
            boolean getters = BeanAccessors.getterInterface(type, options);
            for (Names implemented : type.implemented()) {
                AbstractType declared = abstractsByName.get(implemented.qualifiedName());
                if (declared == null || BeanAccessors.getterInterface(declared, options) == getters
                        || properties(declared.fields()).findAny().isEmpty()) {
                    continue;
                }
                diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.INVALID_OPTION_COMBINATION,
                        "The object type '" + type.names().sdlName() + "' (" + type.origin() + ") is generated as an interface with "
                                + (getters ? "getX()" : "x()") + " accessors (interfaceAccessors " + options.interfaceAccessors()
                                + "), but it implements '" + implemented.sdlName() + "', whose accessors are " + (getters ? "x()" : "getX()")
                                + " because they follow modelStyle " + options.modelStyle() + ", so an implementation would have to declare both."
                                + " Set interfaceAccessors to " + InterfaceAccessors.FOLLOW_MODEL_STYLE + ", or do not select '"
                                + type.names().sdlName() + "' with interfaceTypes.",
                        "interfaceAccessors", type.origin()));
            }
        }
    }

    // a field with arguments belongs to a resolver contract, not to the type
    private static Stream<Field> properties(List<Field> fields) {
        return fields.stream().filter(field -> field.arguments().isEmpty());
    }

    private Property property(Field field) {
        String jvmType = field.result() == ResultShape.VALUE ? "graphql.execution.DataFetcherResult"
                : KotlinJvmTypes.jvmType(field.type());
        return property(field.sdlName(), field.name(), jvmType);
    }

    private Property property(InputField field) {
        String jvmType = field.omission() ? "io.micronaut.graphql.tools.input.ArgumentValue" : KotlinJvmTypes.jvmType(field.type());
        return property(field.sdlName(), field.name(), jvmType);
    }

    private Property property(String sdlName, String identifier, String jvmType) {
        String written = "get" + BeanAccessors.suffix(identifier);
        // Kotlin keeps a name such as isOpen as the name of its getter
        List<String> getters = List.of(options.language() == Language.KOTLIN && identifier.length() > 2 && identifier.startsWith("is")
                && !Character.isLowerCase(identifier.charAt(2)) ? identifier : written);
        // Kotlin overloads on the return type of the JVM signature, Java and Groovy sources cannot
        return new Property(sdlName, identifier, getters.stream()
                .map(getter -> new Accessor(getter, options.language() == Language.KOTLIN ? jvmType : "")).toList());
    }

    private void accessors(Names owner, List<Property> properties, Origin origin) {
        Map<Accessor, Property> seen = new HashMap<>();
        for (Property property : properties) {
            String key = owner.sdlName() + "." + property.sdlName();
            for (Accessor accessor : property.accessors()) {
                // Kotlin overloads Object.getClass
                if (accessor.name().equals("getClass") && options.language() != Language.KOTLIN) {
                    error(Diagnostic.OBJECT_METHOD_NAME, "The field '" + key + "' (" + origin + ") generates the accessor getClass,"
                            + " which clashes with a method of java.lang.Object. " + Lowering.RENAME_ADVICE + key + ".", origin);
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

    // the emitter names the property of a model field, so this asks it: a guarded or interface-implementing field is written under the
    // property of its getter
    private void groovyProperties(ModelType type, Map<String, AbstractType> abstractsByName) {
        Map<String, Field> seen = new HashMap<>();
        for (Field field : properties(type.fields()).toList()) {
            List<AppliedDirective> inherited = BeanAccessors.interfaceDirectives(field.name(), type.implemented(), abstractsByName);
            boolean implementing = GroovyProperties.implementing(field.name(), type.implemented(), abstractsByName);
            String property = GroovyProperties.propertyName(field.name(), field.directives(), inherited, options, true, implementing);
            boolean declared = BeanAccessors.interfaceDeclares(field.name(), type.implemented(), abstractsByName);
            groovyMember(type.names(), field.sdlName(), field.name(), declared ? declaredByInterface(property) : property, field.origin());
            Field first = seen.putIfAbsent(property, field);
            // two equal identifiers are the collision of identifierMappings, which is reported on its own, and so is a constant that
            // both fields generate
            if (first == null || first.name().equals(field.name()) || reported(field.origin())) {
                continue;
            }
            String key = type.names().sdlName() + "." + field.sdlName();
            error(Diagnostic.NAME_COLLISION, "The fields '" + first.sdlName() + "' and '" + field.sdlName() + "' of '"
                    + type.names().sdlName() + "' (" + type.origin() + ") both generate the Groovy property " + property + "."
                    + renamed(first, property) + renamed(field, property) + " " + Lowering.RENAME_ADVICE + key + ".", field.origin());
        }
    }

    // the getter getMetaClass of an interface is that of the property metaClass, whichever of the two spellings the field has
    private static String declaredByInterface(String name) {
        return name.equals("MetaClass") ? "metaClass" : name;
    }

    // every Groovy class has a metaClass of its own; a property threadsafe that another identifier gives is a word of the grammar, while
    // Lowering leaves an identifier of that name to the check of the keywords
    private void groovyMember(Names owner, String sdlName, String identifier, String property, Origin origin) {
        if (property.equals("metaClass") || property.equals("threadsafe") && !identifier.equals(property)) {
            String key = owner.sdlName() + "." + sdlName;
            error(Diagnostic.RESERVED_NAME, "The field '" + key + "' (" + origin + ") is generated as the Groovy property " + property
                    + ", which a Groovy class cannot declare. " + Lowering.RENAME_ADVICE + key + ".", origin);
        }
    }

    private static String renamed(Field field, String property) {
        return field.name().equals(property) ? "" : " The field '" + field.sdlName() + "' is written as the property of its getter get"
                + BeanAccessors.suffix(field.name()) + ".";
    }

    private boolean reported(Origin origin) {
        return diagnostics.stream().anyMatch(it -> it.isError() && Diagnostic.NAME_COLLISION.equals(it.code()) && origin.equals(it.origin()));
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
