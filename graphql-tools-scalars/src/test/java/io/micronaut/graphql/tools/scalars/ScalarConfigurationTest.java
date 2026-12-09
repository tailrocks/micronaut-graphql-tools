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
package io.micronaut.graphql.tools.scalars;

import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A configuration value that a scalar cannot use fails the startup, and the message names the key. */
class ScalarConfigurationTest {

    static Map<String, Object> properties(Object... keysAndValues) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            properties.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return properties;
    }

    static Stream<Arguments> invalidValues() {
        return Stream.of(
                Arguments.of("local-date.name", "2Date"),
                Arguments.of("local-date.name", "Local-Date"),
                Arguments.of("local-date.name", "__Date"),
                Arguments.of("local-date.name", " "),
                Arguments.of("local-date.name", ""),
                Arguments.of("local-date.format", "not a pattern {"),
                Arguments.of("local-date.format", " "),
                Arguments.of("duration.format", "dd/MM/yyyy"),
                Arguments.of("period.format", "seconds"),
                Arguments.of("json.format", "iso"),
                Arguments.of("uuid.format", "iso"),
                Arguments.of("positive-int.format", "iso")
        );
    }

    static Stream<String> misspelledKeys() {
        return Stream.of("local-date.nmae", "uuid.enable", "json.fromat", "instant.formats");
    }

    /** Runs the context the way the specs did: the failure is raised while the context starts or while the mappings load. */
    private static void loadMappings(Map<String, Object> properties) {
        ApplicationContext context = ApplicationContext.run(properties, "test");
        try {
            context.getBeansOfType(GraphQLScalarMapping.class);
        } finally {
            context.close();
        }
    }

    @ParameterizedTest(name = "{0} = ''{1}'' fails with a message that names the key")
    @MethodSource("invalidValues")
    void aValueThatAScalarCannotUseFailsWithAMessageThatNamesTheKey(String key, String value) {
        String fullKey = "micronaut.graphql.tools.scalars." + key;
        Exception e = assertThrows(Exception.class, () -> loadMappings(
                properties(fullKey, value, "micronaut.graphql.tools.eager-init", false)));

        assertTrue(e.getMessage().contains(fullKey));
    }

    @Test
    void anUnknownScalarIdListsTheValidIds() {
        Exception e = assertThrows(Exception.class, () -> loadMappings(
                properties("micronaut.graphql.tools.scalars.local-dat.enabled", false,
                        "micronaut.graphql.tools.eager-init", false)));

        assertTrue(e.getMessage().contains("micronaut.graphql.tools.scalars.local-dat"));
        for (StandardScalar scalar : StandardScalar.values()) {
            assertTrue(e.getMessage().contains(scalar.getId()));
        }
    }

    @ParameterizedTest(name = "the misspelled property {0} under a valid scalar id fails the startup and is named with the valid ones")
    @MethodSource("misspelledKeys")
    void theMisspelledPropertyFailsTheStartupAndIsNamedWithTheValidOnes(String key) {
        String fullKey = "micronaut.graphql.tools.scalars." + key;
        Exception e = assertThrows(Exception.class, () -> loadMappings(
                properties(fullKey, "x", "micronaut.graphql.tools.eager-init", false)));

        assertTrue(e.getMessage().contains(fullKey));
        for (String valid : List.of("enabled", "name", "format")) {
            assertTrue(e.getMessage().contains(valid));
        }
    }

    @Test
    void theConfigurationBindsEnabledNameAndFormatOfEachScalar() {
        ApplicationContext context = ApplicationContext.run(properties(
                "micronaut.graphql.tools.scalars.local-date.name", "Date",
                "micronaut.graphql.tools.scalars.local-date.format", "dd/MM/yyyy",
                "micronaut.graphql.tools.scalars.uuid.enabled", false,
                "micronaut.graphql.tools.eager-init", false), "test");
        ScalarsConfiguration configuration = context.getBean(ScalarsConfiguration.class);
        Collection<String> names;
        try {
            names = context.getBeansOfType(GraphQLScalarMapping.class).stream()
                    .map(GraphQLScalarMapping::getName)
                    .collect(Collectors.toList());
        } finally {
            context.close();
        }

        assertTrue(configuration.isEnabled());
        assertEquals(Set.of("local-date", "uuid"), configuration.getScalars().keySet());
        assertEquals("Date", configuration.get(StandardScalar.LOCAL_DATE).getName());
        assertEquals("dd/MM/yyyy", configuration.get(StandardScalar.LOCAL_DATE).getFormat());
        assertFalse(configuration.get(StandardScalar.UUID).isEnabled());
        assertNull(configuration.get(StandardScalar.INSTANT));
        assertTrue(names.contains("Date"));
        assertFalse(names.contains("UUID"));
        assertFalse(names.contains("LocalDate"));
        assertEquals(StandardScalar.values().length - 1, names.size());
    }

    @Test
    void theMasterSwitchTurnsTheModuleOff() {
        ApplicationContext context = ApplicationContext.run(properties(
                "micronaut.graphql.tools.scalars.enabled", false,
                "micronaut.graphql.tools.eager-init", false), "test");
        ScalarsConfiguration configuration = context.getBean(ScalarsConfiguration.class);
        Collection<GraphQLScalarMapping> mappings;
        try {
            mappings = context.getBeansOfType(GraphQLScalarMapping.class);
        } finally {
            context.close();
        }

        assertFalse(configuration.isEnabled());
        assertTrue(mappings.isEmpty());
        assertEquals("micronaut.graphql.tools.scalars.enabled", ScalarsConfiguration.ENABLED_CONFIG);
    }

    @Test
    void theFormatsOfTheScalarsThatAcceptTheKeywordIsoAcceptItInAnyCase() {
        ApplicationContext context = ApplicationContext.run(properties(
                "micronaut.graphql.tools.scalars.instant.format", "ISO",
                "micronaut.graphql.tools.scalars.local-date.format", "iso",
                "micronaut.graphql.tools.eager-init", false), "test");
        Collection<String> names;
        try {
            names = context.getBeansOfType(GraphQLScalarMapping.class).stream()
                    .map(GraphQLScalarMapping::getName)
                    .collect(Collectors.toList());
        } finally {
            context.close();
        }

        assertTrue(names.containsAll(List.of("Instant", "LocalDate")));
    }

}
