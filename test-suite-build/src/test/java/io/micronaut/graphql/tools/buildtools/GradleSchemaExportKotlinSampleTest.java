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
package io.micronaut.graphql.tools.buildtools;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The schema export of a Kotlin application, compiled with KSP2: the same assertions as the Java sample. */
class GradleSchemaExportKotlinSampleTest {

    @Test
    void theTaskExportsTheCustomizedRuntimeSchemaAsBothFormats() {
        GradleSample sample = GradleSample.copyOf("schema-export-gradle-kotlin", "export");

        BuildResult built = sample.withArguments("--configuration-cache", "-Dmicronaut.environments=schema-export-test")
                .build(":application:exportGraphQLSchema");

        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":application:exportGraphQLSchema"), built.getOutput());
        String sdl = Files.read(sample.file("application/build/graphql-schema/schema.graphqls"));
        String introspection = Files.read(sample.file("application/build/graphql-schema/introspection.json"));
        assertTrue(sdl.contains("type Query"), sdl);
        assertTrue(sdl.contains("greeting: String!"), sdl);
        assertTrue(sdl.contains("Customized at build time"), sdl);
        assertTrue(sdl.contains("Environment customizer active"), sdl);
        assertTrue(introspection.contains("\"__schema\""), introspection);
        assertTrue(introspection.contains("\"greeting\""), introspection);
        assertTrue(introspection.contains("Customized at build time"), introspection);
        assertTrue(introspection.contains("Environment customizer active"), introspection);

        BuildResult exportedAgain = sample.withArguments("--configuration-cache", "-Dmicronaut.environments=schema-export-test")
                .build(":application:exportGraphQLSchema");
        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(exportedAgain, ":application:exportGraphQLSchema"), exportedAgain.getOutput());
        assertTrue(exportedAgain.getOutput().contains("Reusing configuration cache."), exportedAgain.getOutput());
        assertTrue(Files.read(sample.file("application/build/graphql-schema/schema.graphqls")).contains("Customized at build time"));
        assertTrue(Files.read(sample.file("application/build/graphql-schema/introspection.json")).contains("Customized at build time"));
    }
}
