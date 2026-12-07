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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.beans.BeanProperty;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.input.ArgumentValue;
import io.micronaut.graphql.tools.internal.wiring.GeneratedBindingsIndex;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Builds the instance of an input class from the {@code Map} that graphql-java coerced for an input object: the class is
 * instantiated through its introspected constructor, then every input field that the map holds and the constructor did
 * not take is set through its {@link BeanProperty}. A field the map lacks is left alone, except an {@link ArgumentValue}
 * field, which becomes {@link ArgumentValue#omitted()}. One converter per input type, built at startup and immutable
 * once built: a {@link Builder} collects the fields while the schema is bound, before the first request.
 *
 * @since 1.0.0
 */
@Internal
public final class InputObjectConverter implements ValueConverter {

    private static final Object ABSENT = new Object();

    private final Class<?> type;
    private final BeanIntrospection<Object> introspection;
    private final Object[] constructorDefaults;
    private final Slot[] constructorSlots;
    private final Slot[] propertySlots;
    private final Slot[] nullableConstructorSlots;
    private final GeneratedBindingsIndex.InputBinding generatedConstructor;

    private InputObjectConverter(Builder builder) {
        this.introspection = builder.introspection;
        this.type = builder.introspection.getBeanType();
        Argument<?>[] arguments = builder.constructorArguments;
        this.constructorDefaults = new Object[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            constructorDefaults[i] = defaultValue(arguments[i].getType());
        }
        this.constructorSlots = builder.pending.stream().filter(it -> it.index >= 0).toArray(Slot[]::new);
        this.nullableConstructorSlots = Arrays.stream(constructorSlots).filter(Slot::nullable).toArray(Slot[]::new);
        this.propertySlots = builder.pending.stream().filter(it -> it.index < 0).toArray(Slot[]::new);
        this.generatedConstructor = builder.generatedConstructor;
    }

    /**
     * @param introspection the introspection of the input class
     * @return a builder that collects the input fields; {@link Builder#build()} produces the immutable converter
     */
    public static Builder builder(BeanIntrospection<Object> introspection) {
        return new Builder(introspection, null);
    }

    /**
     * @param introspection the introspection of the input class
     * @param generatedConstructor a generated constructor candidate, or null when no candidate is available
     * @return a builder that collects the fields
     */
    public static Builder builder(BeanIntrospection<Object> introspection,
                                  @Nullable GeneratedBindingsIndex.InputBinding generatedConstructor) {
        return new Builder(introspection, generatedConstructor);
    }

    @Override
    @Nullable
    public Object convert(@Nullable Object value) {
        if (value == null || type.isInstance(value)) {
            return value;
        }
        if (!(value instanceof Map<?, ?> map)) {
            throw new InputConversionException("expected an input object", "Expected an input object for "
                    + type.getName() + ", got " + value.getClass().getName(), null);
        }
        Object bean;
        if (constructorDefaults.length == 0) {
            bean = generatedConstructor == null ? introspection.instantiate() : generatedConstructor.construct(new Object[0]);
        } else {
            Object[] arguments = constructorDefaults.clone();
            boolean explicitNull = false;
            for (Slot slot : constructorSlots) {
                Object converted = slot.read(map);
                if (converted != ABSENT) {
                    arguments[slot.index] = converted;
                    explicitNull |= converted == null && slot.nullable;
                }
            }
            bean = generatedConstructor == null ? introspection.instantiate(false, arguments)
                    : generatedConstructor.construct(arguments);
            // A generated constructor is only used for exact generated Java classes, which apply no default for a null
            if (explicitNull && generatedConstructor == null) {
                bean = restoreExplicitNulls(bean, map);
            }
        }
        for (Slot slot : propertySlots) {
            Object converted = slot.read(map);
            if (converted != ABSENT) {
                slot.property.set(bean, converted);
            }
        }
        return bean;
    }

    /**
     * The introspected constructor of a Kotlin class applies the default argument for a {@code null}, so a field that the
     * client sent as {@code null} reached the bean as its default. The bean is rebuilt with {@code null} for such a field.
     */
    private Object restoreExplicitNulls(Object bean, Map<?, ?> map) {
        Object result = bean;
        for (Slot slot : nullableConstructorSlots) {
            if (map.get(slot.name) == null && map.containsKey(slot.name) && slot.property.get(result) != null) {
                result = slot.property.withValue(result, null);
            }
        }
        return result;
    }

    @Nullable
    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return Boolean.FALSE;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        return 0d;
    }

    /**
     * Collects the input fields while the schema is bound. Runs at startup only; the converter it builds is immutable.
     */
    public static final class Builder {

        private final BeanIntrospection<Object> introspection;
        private final Argument<?>[] constructorArguments;
        private final List<Slot> pending = new ArrayList<>();
        @Nullable
        private final GeneratedBindingsIndex.InputBinding generatedConstructor;

        private Builder(BeanIntrospection<Object> introspection,
                        @Nullable GeneratedBindingsIndex.InputBinding generatedConstructor) {
            this.introspection = introspection;
            this.constructorArguments = introspection.getConstructorArguments();
            List<String> argumentNames = Arrays.stream(constructorArguments).map(Argument::getName).toList();
            this.generatedConstructor = generatedConstructor != null
                    && generatedConstructor.fieldOrder().equals(argumentNames) ? generatedConstructor : null;
        }

        /**
         * Adds an input field.
         *
         * @param name          the name of the input field, which is the name of the property unless {@code @GraphQLField} renames it
         * @param property      the property that holds it
         * @param converter     the converter of its value
         * @param argumentValue whether the property is an {@link ArgumentValue}
         */
        public void addField(String name, BeanProperty<Object, Object> property, ValueConverter converter,
                             boolean argumentValue) {
            int index = -1;
            for (int i = 0; i < constructorArguments.length; i++) {
                if (constructorArguments[i].getName().equals(property.getName())) {
                    index = i;
                }
            }
            Class<?> target = index >= 0 ? constructorArguments[index].getType() : property.getType();
            boolean nullable = index >= 0 && !argumentValue && !target.isPrimitive() && !property.isWriteOnly()
                    && constructorArguments[index].isNullable();
            pending.add(new Slot(name, property, converter == ValueConverters.IDENTITY ? null : converter,
                    argumentValue, target.isPrimitive(), nullable, index));
        }

        /**
         * @return the converter, ready for requests
         */
        public InputObjectConverter build() {
            return new InputObjectConverter(this);
        }

        /**
         * @return whether the generated constructor candidate has the exact introspected argument order
         */
        public boolean usesGeneratedConstructor() {
            return generatedConstructor != null;
        }
    }

    private record Slot(String name, BeanProperty<Object, Object> property, @Nullable ValueConverter converter,
                        boolean argumentValue, boolean primitive, boolean nullable, int index) {

        Object read(Map<?, ?> map) {
            Object raw = map.get(name);
            if (raw == null && !map.containsKey(name)) {
                return argumentValue ? ArgumentValue.omitted() : ABSENT;
            }
            Object converted;
            try {
                converted = raw == null || converter == null ? raw : converter.convert(raw);
            } catch (InputConversionException e) {
                throw e.within(name);
            }
            if (argumentValue) {
                return ArgumentValue.ofNullable(converted);
            }
            return converted == null && primitive ? ABSENT : converted;
        }
    }

}
