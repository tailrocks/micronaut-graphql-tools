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
package example.config;

import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.ConfigurationReader;
import io.micronaut.context.annotation.EachProperty;
import io.micronaut.inject.BeanDefinition;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The configuration that the library's modules declare (the core, the scalars, Micrometer and OpenTelemetry modules are on the
 * classpath of this suite) loads without a duplicate: no two configuration classes bind one prefix, and no module ships an
 * application configuration file that could define a key a second time next to the one of the application.
 */
class ConfigurationDeclarationsTest {

    private static final List<String> LIBRARY_ROOTS = List.of("micronaut.graphql.tools", "graphql.graphql-apollo-ws", "micronaut.metrics.binders.graphql");

    @Test
    void bindsEveryLibraryConfigurationPrefixOnce() {
        try (ApplicationContext context = ApplicationContext.run("test")) {
            Map<String, List<String>> classesByPrefix = new TreeMap<>();
            for (BeanDefinition<?> definition : context.getAllBeanDefinitions()) {
                if (definition.hasStereotype(ConfigurationReader.class)) {
                    String prefix = definition.stringValue(ConfigurationReader.class, "prefix").orElse("");
                    if (LIBRARY_ROOTS.stream().anyMatch(root -> prefix.equals(root) || prefix.startsWith(root + "."))) {
                        // A class under @EachProperty reads the entries below a prefix that another class reads as a whole (the scalars)
                        String kind = definition.hasStereotype(EachProperty.class) ? "each " : "";
                        classesByPrefix.computeIfAbsent(kind + prefix, key -> new ArrayList<>()).add(definition.getBeanType().getName());
                    }
                }
            }
            assertTrue(classesByPrefix.containsKey("micronaut.graphql.tools"), "the core configuration is declared: " + classesByPrefix);
            assertTrue(classesByPrefix.containsKey("graphql.graphql-apollo-ws"), "the Apollo configuration is declared: " + classesByPrefix);
            assertTrue(classesByPrefix.containsKey("micronaut.graphql.tools.scalars") && classesByPrefix.containsKey("each micronaut.graphql.tools.scalars.*"),
                    "the scalars configuration is declared: " + classesByPrefix);
            classesByPrefix.forEach((prefix, classes) -> assertEquals(1, classes.size(), "prefix " + prefix + " is bound by " + classes));
        }
    }

    @Test
    void shipsNoApplicationConfigurationFileInALibraryJar() throws IOException {
        // A native image holds every resource, the ones of the suite included, under the protocol `resource`: it cannot tell a library jar
        // from the suite itself. The JVM run of this test checks the jars.
        Assumptions.assumeTrue(System.getProperty("org.graalvm.nativeimage.imagecode") == null, "the classpath of a native image has no jars");
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        List<String> inJars = new ArrayList<>();
        for (String name : List.of("application.yml", "application.yaml", "application.properties", "application.json", "application.toml")) {
            for (URL url : Collections.list(loader.getResources(name))) {
                if (!"file".equals(url.getProtocol())) {
                    inJars.add(url.toString());
                }
            }
        }
        assertEquals(List.of(), inJars, "a dependency of the suite ships an application configuration file");
    }

}
