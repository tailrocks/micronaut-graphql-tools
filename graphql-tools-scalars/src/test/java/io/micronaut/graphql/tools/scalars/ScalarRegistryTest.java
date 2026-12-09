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

import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the registered scalar bean set; execution behavior is shared by the TCK scenarios. */
class ScalarRegistryTest extends AbstractScalarsTest {

    static final String MINIMAL = "ScalarRegistrySpec.minimal";

    @Test
    void theMasterSwitchTurnsEveryScalarMappingOff() {
        startContext("schema { query: Query } type Query { ok: String }", MINIMAL,
                Map.of("micronaut.graphql.tools.scalars.enabled", "false"));

        assertTrue(applicationContext.getBeansOfType(GraphQLScalarMapping.class).isEmpty());
    }

    @Test
    void theModuleRegistersEveryStandardScalarOnce() {
        startContext("schema { query: Query } type Query { ok: String }", MINIMAL);
        List<String> names = applicationContext.getBeansOfType(GraphQLScalarMapping.class).stream()
                .map(GraphQLScalarMapping::getName)
                .sorted()
                .collect(Collectors.toList());
        List<String> expected = Arrays.stream(StandardScalar.values())
                .map(StandardScalar::getDefaultName)
                .sorted()
                .collect(Collectors.toList());

        assertEquals(expected, names);
    }

    @Requires(property = "spec.name", value = MINIMAL)
    @Singleton
    @GraphQLRootResolver
    static class MinimalQuery {

        String ok() {
            return "ok";
        }

    }

}
