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

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The post-compile verification of a Kotlin build: the binding classes come from the KSP2 processor, the Kotlin sample of {@link PostCompileGradleSampleTest}. */
class PostCompileGradleKotlinSampleTest {

    private static final String MANIFEST = "build/reports/graphql-tools/binding.manifest";
    private static final String SAMPLE = "kotlin-ksp";

    @Test
    void verifiesKspKotlinOutputAfterCompilation() {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification(SAMPLE, "kotlin-postcompile-verification");
        BuildResult built = sample.build("verifyGraphQL");

        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":compileKotlin"), built.getOutput());
        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":verifyGraphQL"), built.getOutput());
        Path manifest = sample.file(MANIFEST);
        assertTrue(java.nio.file.Files.isRegularFile(manifest), built.getOutput());
        String content = Files.read(manifest);
        assertTrue(content.startsWith("# graphql-binding-manifest 2\n"), content);
        assertTrue(content.contains("Query.book("), content);
    }

    @Test
    void verifierRejectsAnotherVersionOnTheRuntimeClasspath() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification(SAMPLE, "kotlin-postcompile-runtime-version")
                .withArguments("--configuration-cache");
        Path repository = sample.file("mismatched-repository");
        GradlePluginConsumerTest.publishEmptyArtifact(repository, "micronaut-graphql-tools-scalars", "9.9.9");
        sample.withRepositoryForTheGroup("maven(url = uri(\"mismatched-repository\"))");
        Files.replace(sample.file("build.gradle.kts"), "dependencies {\n",
                "dependencies {\n    runtimeOnly(\"io.micronaut.graphql.tools:micronaut-graphql-tools-scalars:9.9.9\")\n");
        java.nio.file.Files.createDirectories(sample.file(MANIFEST).getParent());
        java.nio.file.Files.writeString(sample.file(MANIFEST), "stale manifest");

        BuildResult failed = sample.buildAndFail("verifyGraphQL");

        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":verifyGraphQL"), failed.getOutput());
        assertTrue(failed.getTasks().stream().noneMatch(task -> task.getPath().contains("generateGraphQL")), failed.getOutput());
        assertTrue(failed.getOutput().contains("do not have one version. The plugin io.micronaut.graphql.tools is "
                + Environment.GRAPHQL_TOOLS_VERSION), failed.getOutput());
        assertTrue(failed.getOutput().contains("runtimeClasspath: micronaut-graphql-tools-scalars 9.9.9"), failed.getOutput());
        assertFalse(java.nio.file.Files.exists(sample.file(MANIFEST)), failed.getOutput());
    }

    @Test
    void verifierAlsoRejectsAnotherGeneratorVersion() {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification(SAMPLE, "kotlin-postcompile-generator-version");
        GradlePluginConsumerTest.publishEmptyArtifact(sample.file("mismatched-repository"), "micronaut-graphql-tools-codegen", "9.9.9");
        sample.withRepositoryForTheGroup("maven(url = uri(\"mismatched-repository\"))");
        Files.replace(sample.file("build.gradle.kts"), "dependencies {\n",
                "dependencies {\n    add(\"graphqlToolsCodegen\", \"io.micronaut.graphql.tools:micronaut-graphql-tools-codegen:9.9.9\")\n");

        BuildResult failed = sample.buildAndFail("verifyGraphQL");

        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":verifyGraphQL"), failed.getOutput());
        assertTrue(failed.getTasks().stream().noneMatch(task -> task.getPath().contains("generateGraphQL")), failed.getOutput());
        assertTrue(failed.getOutput().contains("graphqlToolsCodegenClasspath: micronaut-graphql-tools-codegen 9.9.9"), failed.getOutput());
    }
}
