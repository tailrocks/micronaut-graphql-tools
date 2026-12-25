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
package io.micronaut.graphql.tools.internal.checks;

import io.micronaut.context.BeanContext;
import io.micronaut.context.annotation.ConfigurationReader;
import io.micronaut.context.annotation.Context;
import io.micronaut.context.env.Environment;
import io.micronaut.context.exceptions.ConfigurationException;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Order;
import io.micronaut.core.convert.ConversionContext;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.naming.NameUtils;
import io.micronaut.core.naming.conventions.StringConvention;
import io.micronaut.core.order.Ordered;
import io.micronaut.core.type.Argument;
import io.micronaut.core.value.PropertyCatalog;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.inject.MethodInjectionPoint;
import io.micronaut.inject.qualifiers.Qualifiers;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fails the startup when a value of a setting of the library cannot be converted and would otherwise be left out without a
 * word: Micronaut leaves it out where the setter accepts {@code null} and where it is an entry of a map, and it reads any
 * word but a few as {@code false}, so that a typing error would switch a setting off, for example
 * {@code execution.timeout}. A duration is checked too, because the bean that reads it may be created later than the start.
 * Every other value that cannot be converted fails where its bean is created, with a message that
 * names the key and the value, and an entry of a map of constants is validated by the class that reads the map.
 *
 * <p>The keys are those of the setters of the configuration beans of the library, of every module on the class path, so that
 * a new setting is covered without a change here. An empty value, and a placeholder that cannot be resolved, mean what they
 * meant without this class. The types come from the bean definitions, not from reflection.</p>
 */
@Internal
@Context
@Order(Ordered.HIGHEST_PRECEDENCE)
final class SettingsCheck {

    private static final String PACKAGE = "io.micronaut.graphql.tools.";
    private static final Set<String> BOOLEANS = Set.of("true", "false", "yes", "no", "y", "n", "on", "off", "1", "0");
    /** The switches that no configuration bean holds. A bean requirement compares them with the text true or false. */
    private static final List<String> SWITCHES = List.of("micronaut.graphql.tools.security.enabled", "micronaut.graphql.tools.upload.enabled");

    /** The setting for which a bare {@code 0} does not convert and means what it says, off, as the guide documents. */
    private static final String ZERO_IS_OFF = "micronaut.graphql.tools.graphql-ws.ping-interval";

    private final Environment environment;
    private final ConversionService conversionService;
    private final Set<String> problems = new LinkedHashSet<>();

    SettingsCheck(BeanContext beanContext, Environment environment, ConversionService conversionService) {
        this.environment = environment;
        this.conversionService = conversionService;
        for (BeanDefinition<?> definition : beanContext.getBeanDefinitions(Qualifiers.byStereotype(ConfigurationReader.class))) {
            if (definition.getBeanType().getName().startsWith(PACKAGE)) {
                check(definition);
            }
        }
        for (String key : SWITCHES) {
            Object value = value(key);
            if (isSet(value) && !"true".equals(value.toString()) && !"false".equals(value.toString())) {
                problem(key, value, "true or false");
            }
        }
        if (!problems.isEmpty()) {
            throw new ConfigurationException(String.join(" ", problems));
        }
    }

    private void check(BeanDefinition<?> definition) {
        String prefix = definition.stringValue(ConfigurationReader.class, "prefix").orElse(null);
        if (prefix == null) {
            return;
        }
        List<String> prefixes = new ArrayList<>();
        int each = prefix.indexOf(".*");
        if (each < 0) {
            prefixes.add(prefix);
        } else {
            String base = prefix.substring(0, each);
            for (String name : environment.getPropertyEntries(base, PropertyCatalog.RAW)) {
                prefixes.add(base + "." + name + prefix.substring(each + 2));
            }
        }
        for (MethodInjectionPoint<?, ?> method : definition.getInjectedMethods()) {
            String name = method.getName();
            Argument<?>[] arguments = method.getArguments();
            if (arguments.length == 1 && name.startsWith("set") && isSilent(arguments[0])) {
                String property = NameUtils.hyphenate(NameUtils.decapitalize(name.substring(3)), true);
                for (String own : prefixes) {
                    check(own + "." + property, arguments[0]);
                }
            }
        }
    }

    /** Whether a value that cannot be converted leaves this setter uncalled, or calls it with something else. */
    private static boolean isSilent(Argument<?> argument) {
        if (Map.class.isAssignableFrom(argument.getType())) {
            return !argument.getTypeParameters()[1].getType().isEnum();
        }
        // a nested configuration bean has no value of its own
        return argument.getType() == boolean.class
                // a bean of the library that the first connection creates, for example, would fail only then
                || argument.getType() == Duration.class
                || argument.isNullable() && !argument.getType().getName().startsWith(PACKAGE);
    }

    private void check(String key, Argument<?> argument) {
        if (Map.class.isAssignableFrom(argument.getType())) {
            Argument<?> type = argument.getTypeParameters()[1];
            environment.getProperties(key, StringConvention.RAW)
                    .forEach((entry, value) -> convertEntry(key + "." + entry, value, type));
        } else {
            convert(key, value(key), argument);
        }
    }

    /** An entry of a map in the bracket form can arrive as a map of its own. */
    private void convertEntry(String key, Object value, Argument<?> type) {
        if (value instanceof Map<?, ?> nested) {
            nested.forEach((entry, of) -> convertEntry(key.endsWith(".") ? key + entry : key + "." + entry, of, type));
        } else {
            convert(key, value, type);
        }
    }

    private void convert(String key, Object value, Argument<?> type) {
        if (!isSet(value) || ZERO_IS_OFF.equals(key) && "0".equals(value.toString())) {
            return;
        }
        if (type.getType() == boolean.class || type.getType() == Boolean.class) {
            if (!BOOLEANS.contains(value.toString().toLowerCase(Locale.ROOT))) {
                problem(key, value, "true or false");
            }
        } else if (!converts(value, type)) {
            problem(key, value, describe(type.getType()));
        }
    }

    private boolean converts(Object value, Argument<?> type) {
        try {
            return conversionService.convert(value, ConversionContext.of(type)).isPresent();
        } catch (RuntimeException e) {
            // some converters throw instead, for example the one of a time zone
            return false;
        }
    }

    private Object value(String key) {
        try {
            return environment.getProperty(key, Object.class).orElse(null);
        } catch (ConfigurationException e) {
            // a placeholder that cannot be resolved fails where the setting is read, as it did
            return null;
        }
    }

    private static boolean isSet(Object value) {
        return value != null && !(value instanceof CharSequence text && text.toString().isBlank());
    }

    private static String describe(Class<?> type) {
        if (type == Duration.class) {
            return "a duration, such as 500ms, 10s or 2m";
        }
        if (type == Integer.class || type == int.class) {
            return "a whole number";
        }
        return "a " + type.getSimpleName();
    }

    private void problem(String key, Object value, String expected) {
        problems.add("The setting " + key + " has the value '" + value + "', which is not " + expected
                + ". Fix: correct the value, or remove the key.");
    }
}
