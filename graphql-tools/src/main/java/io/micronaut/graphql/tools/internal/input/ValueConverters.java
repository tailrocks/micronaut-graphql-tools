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
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.type.Argument;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.IntFunction;

/**
 * The {@link ValueConverter}s that need no input class: scalars, enums and lists. Built once per argument or input field
 * at startup.
 *
 * @since 1.0.0
 */
@Internal
public final class ValueConverters {

    /**
     * The value is already the declared type: a {@code String}, a {@code Boolean}, an {@code Integer} (an {@code int}
     * parameter takes it unboxed), an enum constant (the values provider of the enum makes graphql-java coerce to it) and
     * the other values graphql-java coerces to exactly the declared class.
     */
    public static final ValueConverter IDENTITY = value -> value;

    private static final ValueConverter FLOAT = value -> value == null || value instanceof Float
            ? value : (Object) ((Number) value).floatValue();

    private static final Map<Class<?>, Class<?>> WRAPPERS = Map.of(
            boolean.class, Boolean.class,
            byte.class, Byte.class,
            char.class, Character.class,
            short.class, Short.class,
            int.class, Integer.class,
            long.class, Long.class,
            float.class, Float.class,
            double.class, Double.class
    );

    private ValueConverters() {
    }

    /**
     * @param declared a class a built-in scalar maps to
     * @return the converter: graphql-java coerces Float to a {@code Double}, so only a {@code float} needs a conversion
     */
    public static ValueConverter builtIn(Class<?> declared) {
        return declared == float.class || declared == Float.class ? FLOAT : IDENTITY;
    }

    /**
     * @param scalarName        the name of the custom scalar
     * @param declared          a class of a custom scalar's input classes
     * @param conversionService converts a value that is not an instance of the class (the application's
     *                          {@code TypeConverter} beans are registered in it)
     * @return the converter: a value of the declared class passes as is
     */
    public static ValueConverter scalar(String scalarName, Class<?> declared, ConversionService conversionService) {
        Class<?> boxed = WRAPPERS.getOrDefault(declared, declared);
        if (boxed == Object.class) {
            return IDENTITY;
        }
        Argument<?> target = Argument.of(boxed);
        return value -> value == null || boxed.isInstance(value) ? value : convertOrFail(scalarName, conversionService, value, target);
    }

    /**
     * @param listClass the declared collection class
     * @return whether {@link #list} supports it: {@code Iterable}, {@code Collection}, {@code List}, {@code Set},
     * {@code SortedSet}, {@code Deque}, {@code Queue} and the classes that these collections instantiate
     */
    public static boolean isSupportedList(Class<?> listClass) {
        return factory(listClass) != null;
    }

    /**
     * @param listClass the declared collection class, one that {@link #isSupportedList} accepts
     * @param element   the converter of the elements
     * @return the converter: a new mutable collection, in the order of the list
     */
    public static ValueConverter list(Class<?> listClass, ValueConverter element) {
        IntFunction<Collection<Object>> factory = factory(listClass);
        ValueConverter converter = element == IDENTITY ? null : element;
        return value -> {
            if (value == null) {
                return null;
            }
            if (!(value instanceof Collection<?> source)) {
                throw new InputConversionException("expected a list", "Expected a list, got "
                        + value.getClass().getName(), null);
            }
            Collection<Object> result = factory.apply(source.size());
            int index = 0;
            try {
                if (source instanceof List<?> list) {
                    for (int size = list.size(); index < size; index++) {
                        result.add(converter == null ? list.get(index) : converter.convert(list.get(index)));
                    }
                } else {
                    for (Object item : source) {
                        result.add(converter == null ? item : converter.convert(item));
                        index++;
                    }
                }
            } catch (InputConversionException e) {
                throw e.within(index);
            }
            return result;
        };
    }

    @SuppressWarnings("unchecked")
    private static @Nullable IntFunction<Collection<Object>> factory(Class<?> listClass) {
        if (listClass.isAssignableFrom(ArrayList.class)) {
            return ArrayList::new;
        }
        if (listClass.isAssignableFrom(LinkedHashSet.class)) {
            return LinkedHashSet::new;
        }
        if (listClass.isAssignableFrom(TreeSet.class)) {
            return size -> new TreeSet<>();
        }
        if (listClass.isAssignableFrom(LinkedList.class)) {
            return size -> new LinkedList<>();
        }
        return null;
    }

    /**
     * @param scalarName        the name of the scalar, for the error
     * @param conversionService the service to ask
     * @param value             the value to convert
     * @param target            the declared type
     * @return the converted value
     * @throws InputConversionException if no converter handles the pair
     */
    public static @Nullable Object convertOrFail(String scalarName, ConversionService conversionService, Object value,
                                       Argument<?> target) {
        Optional<?> converted = conversionService.convert(value, target);
        if (converted.isEmpty()) {
            throw new InputConversionException("the value is not accepted by the scalar " + scalarName,
                    "Cannot convert " + value.getClass().getName() + " `" + value + "` to "
                            + target.getTypeString(false) + ": register a TypeConverter bean for the pair", null);
        }
        return converted.get();
    }

}
