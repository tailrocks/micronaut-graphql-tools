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
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client convention plugin as the guide shows it: a module that applies {@code io.micronaut.graphql.tools.client}, names its package
 * and the preset of a generated-types client, and an application that depends on it and sees the client library without declaring it.
 */
class ClientConventionSampleTest {

    private static final String SAMPLE = "client-convention";
    private static final String SERDE_WARNING = "does not declare it";

    @Test
    void theConventionGeneratesTheClientAndTheApplicationCompilesAgainstItWithoutDeclaringTheLibrary() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "convention");

        BuildResult built = sample.build("build");

        assertTrue(java.nio.file.Files.exists(sample.file("client/build/classes/java/main/example/books/FindBookQuery.class")),
                "the preset gave the request class of the legacy style, in the model package that is the package name:\n" + built.getOutput());
        assertTrue(java.nio.file.Files.exists(sample.file("client/build/classes/java/main/example/books/type/Genre.class")),
                "the preset gave the split layout");
        assertTrue(java.nio.file.Files.exists(sample.file("app/build/classes/java/main/example/app/BookCaller.class")),
                "the application compiled against the client and the library that the module exposes as an api dependency");
        assertFalse(built.getOutput().contains(SERDE_WARNING), "the module declares the processor: " + built.getOutput());
        Report.record("client-convention builds a module with the client plugin and the preset, and an application that depends on it");
    }

    @Test
    void aModuleWithoutTheSerializationProcessorGetsAWarningThatNamesIt() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "no-serde");
        Files.replace(sample.file("client/build.gradle.kts"), "    annotationProcessor(\"io.micronaut.serde:micronaut-serde-processor\")\n", "");

        BuildResult built = sample.build(":client:generateGraphQL");

        assertTrue(built.getOutput().contains(SERDE_WARNING) && built.getOutput().contains("io.micronaut.serde:micronaut-serde-processor"),
                "the warning names the processor: " + built.getOutput());
        assertFalse(built.getOutput().contains("micronaut-serde-jackson\")"), "the module declares the Jackson module: " + built.getOutput());
    }

    @Test
    void anExplicitOptionOverridesOneOptionOfThePreset() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "override");
        Files.replace(sample.file("client/build.gradle.kts"), "        compatibility = Compatibility.GENERATED_TYPES_CLIENT\n",
                "        compatibility = Compatibility.GENERATED_TYPES_CLIENT\n"
                        + "        client { packageLayout = io.micronaut.graphql.tools.gradle.options.client.ClientPackageLayout.FLAT }\n");
        Files.replace(sample.file("app/src/main/java/example/app/BookCaller.java"), "example.books.type.Genre", "example.books.Genre");

        sample.build("build");

        assertTrue(java.nio.file.Files.exists(sample.file("client/build/classes/java/main/example/books/Genre.class")),
                "the flat layout of the explicit option wins over the split layout of the preset");
        assertTrue(java.nio.file.Files.exists(sample.file("client/build/classes/java/main/example/books/FindBookQuery.class")),
                "the rest of the preset stays");
    }
}
