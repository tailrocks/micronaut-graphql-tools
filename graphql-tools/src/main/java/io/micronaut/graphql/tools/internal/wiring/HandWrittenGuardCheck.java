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
package io.micronaut.graphql.tools.internal.wiring;

import graphql.language.FieldDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.core.beans.BeanProperty;
import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.rules.HandWrittenGuardRule;
import io.micronaut.graphql.tools.internal.exceptions.resolver.HandWrittenGuardNotDeclaredException;
import io.micronaut.graphql.tools.mapping.MappingContext;

import java.lang.annotation.Annotation;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The startup side of {@link HandWrittenGuardRule}: it reads the same facts that the compile-time check reads, from the bean
 * introspections of the class and of the interfaces above it, and fails with the same code. Where the class is not Kotlin, or the
 * Kotlin metadata annotation is not visible (a native image that does not keep it), the class is skipped; the compile-time check
 * is the primary defence.
 */
@Internal
final class HandWrittenGuardCheck {

    private static final String KOTLIN_METADATA = "kotlin.Metadata";

    private HandWrittenGuardCheck() {
    }

    static void check(TypeDefinitionRegistry registry, ObjectTypeDefinition type, FieldDefinition field,
                      BeanIntrospection<?> introspection, BeanProperty<?, ?> property, MappingContext mappingContext) {
        Class<?> beanType = introspection.getBeanType();
        if (beanType.isInterface() || Modifier.isAbstract(beanType.getModifiers()) || !kotlin(beanType)) {
            return;
        }
        Map<Class<?>, Boolean> interfaces = new LinkedHashMap<>();
        collect(beanType, interfaces);
        List<HandWrittenGuardRule.InterfaceProperty> above = new ArrayList<>();
        for (Class<?> parent : interfaces.keySet()) {
            BeanIntrospection<?> parentIntrospection = BeanIntrospector.SHARED.findIntrospection(parent).orElse(null);
            BeanProperty<?, ?> inherited = parentIntrospection == null ? null
                    : parentIntrospection.getProperty(property.getName()).orElse(null);
            if (inherited != null) {
                above.add(new HandWrittenGuardRule.InterfaceProperty(parent.getName(),
                        inherited.getAnnotationMetadata().getDeclaredAnnotationNames()));
            }
        }
        Set<String> own = property.getAnnotationMetadata().getDeclaredAnnotationNames();
        Finding finding = HandWrittenGuardRule.check(registry, type.getName(), field.getName(), beanType.getName(), above, own);
        if (finding != null) {
            throw new HandWrittenGuardNotDeclaredException(finding.sentence() + " Fix: " + finding.fix() + ".", mappingContext);
        }
    }

    private static boolean kotlin(Class<?> type) {
        for (Annotation annotation : type.getDeclaredAnnotations()) {
            if (KOTLIN_METADATA.equals(annotation.annotationType().getName())) {
                return true;
            }
        }
        return false;
    }

    private static void collect(Class<?> type, Map<Class<?>, Boolean> found) {
        for (Class<?> parent : type.getInterfaces()) {
            if (found.putIfAbsent(parent, Boolean.TRUE) == null) {
                collect(parent, found);
            }
        }
    }
}
