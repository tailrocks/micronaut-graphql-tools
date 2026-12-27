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
package io.micronaut.graphql.tools.internal.model;

import io.micronaut.core.annotation.AccessorsStyle;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.beans.BeanMethod;
import io.micronaut.core.beans.BeanProperty;
import io.micronaut.core.naming.NameUtils;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames;
import io.micronaut.graphql.tools.binding.internal.rules.FieldNames;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The properties and methods of a model class by the name of the field they bind: their own name, or the value of
 * {@code @GraphQLField}. A getter or setter that carries the value renames its property: some compilers copy the
 * annotation of a property to its accessors.
 */
@Internal
public final class ModelMemberIndex {

    private final Map<String, List<BeanProperty<Object, Object>>> properties = new HashMap<>();
    private final Map<String, List<BeanMethod<Object, ?>>> methods = new HashMap<>();
    // the fields to which getters and setters renamed a property; of the renames of one property, only the last one binds
    private final Set<String> accessorFields = new HashSet<>();

    public ModelMemberIndex(BeanIntrospection<Object> introspection) {
        Set<String> propertyNames = new HashSet<>();
        introspection.getBeanProperties().forEach(it -> propertyNames.add(it.getName()));
        Map<String, String> accessorRenames = new HashMap<>();
        AnnotationMetadata type = introspection.getAnnotationMetadata();
        List<String> readPrefixes = List.of(type.stringValues(AccessorsStyle.class, "readPrefixes"));
        boolean kotlinAccessors = FieldNames.mayHaveKotlinAccessors(type.hasDeclaredAnnotation(AnnotationNames.KOTLIN_SOURCE),
                introspection.getBeanType().isRecord(), readPrefixes, List.of(type.stringValues(Introspected.class, "accessKind")));
        for (BeanMethod<Object, ?> method : introspection.getBeanMethods()) {
            String declared = declared(method.getAnnotationMetadata());
            String property = FieldNames.accessedProperty(method.getName(), method.getArguments().length,
                    method.getReturnType().getType() == void.class || method.getReturnType().getType() == Void.class,
                    method.getReturnType().getType() == boolean.class
                            || method.getReturnType().getType() == Boolean.class);
            if (declared != null && property != null && propertyNames.contains(property)) {
                // the accessor of a property that carries the name renames the property, it binds no field itself
                accessorRenames.put(property, declared);
                accessorFields.add(FieldNames.ofMember(property, declared));
                continue;
            }
            // a Kotlin accessor that carries the name of its own property, which the JavaBeans rule above does not recognise
            if (declared != null && kotlinAccessors && isKotlinAccessorOfOwnProperty(introspection, method, declared)) {
                continue;
            }
            if (declared != null && readPrefixes.contains("") && isFluentAccessor(introspection, method, declared)) {
                continue;
            }
            methods.computeIfAbsent(FieldNames.ofMember(method.getName(), declared), it -> new ArrayList<>())
                    .add(method);
        }
        for (BeanProperty<Object, Object> property : introspection.getBeanProperties()) {
            String declared = declared(property.getAnnotationMetadata());
            if (declared == null) {
                declared = accessorRenames.get(property.getName());
            }
            properties.computeIfAbsent(FieldNames.ofMember(property.getName(), declared), it -> new ArrayList<>())
                    .add(property);
        }
    }

    // the property has the name that the accessor carries, carries it itself, as it does where the annotation is that of its
    // accessor, and has the accessor's type: a method that is only named like one stays a member of its own
    private static boolean isKotlinAccessorOfOwnProperty(BeanIntrospection<Object> introspection, BeanMethod<Object, ?> method,
                                                         String declared) {
        int parameters = method.getArguments().length;
        return introspection.getProperty(declared)
                .filter(property -> declared.equals(declared(property.getAnnotationMetadata()))
                        && FieldNames.isKotlinAccessor(method.getName(), parameters, declared)
                        && property.getType() == (parameters == 0 ? method.getReturnType().getType() : method.getArguments()[0].getType()))
                .isPresent();
    }

    // with readPrefixes "" an accessor is introspected twice, as a method and as the read method of a property that carries the
    // same annotation; the property may have another name than the method, as Upper() reads the property upper
    private static boolean isFluentAccessor(BeanIntrospection<Object> introspection, BeanMethod<Object, ?> method, String declared) {
        if (method.getArguments().length != 0) {
            return false;
        }
        return introspection.getProperty(method.getName())
                .or(() -> introspection.getProperty(NameUtils.decapitalize(method.getName())))
                .filter(property -> declared.equals(declared(property.getAnnotationMetadata()))
                        && property.getType() == method.getReturnType().getType())
                .isPresent();
    }

    public List<BeanProperty<Object, Object>> properties(String fieldName) {
        return properties.getOrDefault(fieldName, List.of());
    }

    public List<BeanMethod<Object, ?>> methods(String fieldName) {
        return methods.getOrDefault(fieldName, List.of());
    }

    /**
     * @param fieldName the name of a field
     * @return whether a getter or setter renamed a property to the field
     */
    public boolean renamedByAccessor(String fieldName) {
        return accessorFields.contains(fieldName);
    }

    private static String declared(AnnotationMetadata metadata) {
        return metadata.stringValue(GraphQLField.class).orElse(null);
    }
}
