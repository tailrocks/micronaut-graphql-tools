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
package io.micronaut.graphql.tools.visitor;

import graphql.language.FieldDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.TypeName;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.rules.FieldNames;
import io.micronaut.graphql.tools.binding.internal.rules.TypeClassDerivation;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaModel;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.PropertyElement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reads what {@link TypeClassDerivation#handWrittenGuard} needs from the elements of a Kotlin class: the annotations that each introspected
 * interface above the class declares on a property, and the annotations that the class declares on its own property.
 */
final class HandWrittenGuards {

    private static final String INTROSPECTED = "io.micronaut.core.annotation.Introspected";
    private static final String GENERATOR = "io.micronaut.graphql.tools.codegen";

    private HandWrittenGuards() {
    }

    static boolean applies(ClassElement element) {
        return !element.isInterface() && !element.isAbstract() && ElementTypeModel.isKotlin(element) && !generated(element);
    }

    // A class that the code generator wrote carries its guards from the schema (the generator writes every mapped annotation of the
    // interface chain on its own property), so the rule does not apply to it. It carries the generated annotation with the generator
    // as its value; with generatedAnnotation set to the empty string the class has no such mark and is checked like any other.
    static boolean generated(ClassElement element) {
        var metadata = element.getAnnotationMetadata();
        return metadata.getAnnotationNames().stream()
                .anyMatch(name -> Arrays.asList(metadata.stringValues(name)).contains(GENERATOR));
    }

    static List<Finding> findings(SchemaModel schema, ClassElement element, String declared, @Nullable String convention) {
        List<Finding> findings = new ArrayList<>();
        Map<String, ClassElement> interfaces = new LinkedHashMap<>();
        collect(element, interfaces);
        Map<String, PropertyElement> own = properties(element);
        for (ObjectTypeDefinition object : schema.registry().getTypes(ObjectTypeDefinition.class)) {
            if (schema.rootTypeNames().contains(object.getName())
                    || !TypeClassDerivation.matchesClass(object.getName(), element.getSimpleName(), declared, convention)) {
                continue;
            }
            for (PropertyElement property : own.values()) {
                if (property.getAnnotationMetadata().hasAnnotation(AnnotationNames.IGNORE)) {
                    continue;
                }
                String fieldName = FieldNames.ofMember(property.getName(),
                        property.getAnnotationMetadata().stringValue(AnnotationNames.FIELD, "value").orElse(null));
                FieldDefinition field = object.getFieldDefinitions().stream()
                        .filter(it -> it.getName().equals(fieldName)).findFirst().orElse(null);
                if (field == null) {
                    continue;
                }
                List<TypeClassDerivation.InterfaceProperty> above = new ArrayList<>();
                for (ClassElement parent : interfaces.values()) {
                    if (!parent.hasStereotype(INTROSPECTED)) {
                        continue;
                    }
                    PropertyElement inherited = properties(parent).get(property.getName());
                    if (inherited != null) {
                        above.add(new TypeClassDerivation.InterfaceProperty(parent.getName(), names(inherited)));
                    }
                }
                Finding finding = TypeClassDerivation.handWrittenGuard(schema.registry(), object.getName(), fieldName, element.getName(), above,
                        names(property));
                if (finding != null) {
                    findings.add(finding);
                }
            }
        }
        return findings;
    }

    // the coordinates of the interfaces that the object type implements and that declare the field, as the startup reads them: a
    // registered resolver that declares one of them serves the field there, and the startup does not check the class for it
    static List<String> interfaceCoordinates(SchemaModel schema, String objectName, String fieldName) {
        TypeDefinitionRegistry registry = schema.registry();
        List<String> coordinates = new ArrayList<>();
        registry.getType(objectName, ObjectTypeDefinition.class).ifPresent(object -> object.getImplements().stream()
                .filter(TypeName.class::isInstance)
                .map(it -> registry.getType(((TypeName) it).getName(), InterfaceTypeDefinition.class))
                .flatMap(Optional::stream)
                .filter(iface -> iface.getFieldDefinitions().stream().anyMatch(it -> it.getName().equals(fieldName)))
                .forEach(iface -> coordinates.add(iface.getName() + "." + fieldName)));
        return coordinates;
    }

    private static Set<String> names(PropertyElement property) {
        return property.getAnnotationMetadata().getDeclaredAnnotationNames();
    }

    private static Map<String, PropertyElement> properties(ClassElement element) {
        Map<String, PropertyElement> properties = new LinkedHashMap<>();
        for (PropertyElement property : element.getBeanProperties()) {
            properties.putIfAbsent(property.getName(), property);
        }
        return properties;
    }

    // the introspected interfaces above the class, transitively
    private static void collect(ClassElement element, Map<String, ClassElement> found) {
        for (ClassElement parent : element.getInterfaces()) {
            if (found.putIfAbsent(parent.getName(), parent) == null) {
                collect(parent, found);
            }
        }
        // the interfaces of a superclass reach the class too, whatever the class in between declares
        element.getSuperType().ifPresent(superType -> collect(superType, found));
    }
}
