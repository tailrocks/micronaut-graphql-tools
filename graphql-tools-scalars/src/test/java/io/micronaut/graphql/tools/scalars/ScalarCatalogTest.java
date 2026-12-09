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

import io.micronaut.graphql.tools.binding.internal.schema.ScalarCatalog;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScalarCatalogTest {

    @Test
    void theCatalogMapsEachStandardScalarNameToItsJavaClassAndNoStandardScalarIsMissing() {
        Map<String, Class<?>> expected = Arrays.stream(StandardScalar.values())
                .collect(Collectors.toMap(StandardScalar::getDefaultName, StandardScalar::getJavaClass));

        assertEquals(StandardScalar.values().length, expected.size());
        assertEquals(expected, ScalarCatalog.getStandardScalars());
    }

}
