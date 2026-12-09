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

import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.ApplicationContextBuilder;
import org.junit.jupiter.api.AfterEach;

import java.util.LinkedHashMap;
import java.util.Map;

abstract class AbstractScalarsTest {

    protected ApplicationContext applicationContext;

    protected void startContext(String schema, String specName) {
        startContext(schema, specName, Map.of());
    }

    protected void startContext(String schema, String specName, Map<String, Object> config) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("spec.name", specName);
        properties.put("micronaut.graphql.tools.manifest.enabled", true);
        properties.putAll(config);
        ApplicationContextBuilder builder = ApplicationContext.builder(properties, "test");
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry();
        registry.merge(new SchemaParser().parse(schema));
        builder.singletons(registry);
        applicationContext = builder.start();
    }

    @AfterEach
    void closeContext() {
        if (applicationContext != null) {
            applicationContext.close();
        }
    }

}
