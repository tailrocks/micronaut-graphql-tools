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
package io.micronaut.graphql.tools.internal.input;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.core.beans.EnumBeanIntrospection;
import io.micronaut.graphql.tools.annotation.GraphQLField;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The constants of a Java enum, read from its bean introspection (generated at compile time), never by reflection.
 */
@Internal
public final class EnumIntrospections {

    private EnumIntrospections() {
    }

    @SuppressWarnings("unchecked")
    public static Optional<EnumBeanIntrospection<?>> find(Class<?> enumClass) {
        return BeanIntrospector.SHARED.findIntrospection((Class<Object>) enumClass)
                .filter(EnumBeanIntrospection.class::isInstance)
                .map(it -> (EnumBeanIntrospection<?>) it);
    }

    /**
     * The name of the schema enum value that a constant binds: the value of {@code @GraphQLField} on the constant, else its name.
     *
     * @param constant the constant
     * @return the schema name
     */
    public static String schemaName(EnumBeanIntrospection.EnumConstant<?> constant) {
        return constant.getAnnotationMetadata().stringValue(GraphQLField.class)
                .filter(it -> !it.isEmpty()).orElseGet(() -> ((Enum<?>) constant.getValue()).name());
    }

    public static Map<String, Object> constantsByName(EnumBeanIntrospection<?> introspection) {
        Map<String, Object> constants = new LinkedHashMap<>();
        introspection.getConstants().forEach(it -> constants.put(schemaName(it), it.getValue()));
        return constants;
    }

}
