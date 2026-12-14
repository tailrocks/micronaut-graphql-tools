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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The sample application of the guide, which applies the Gradle plugin and implements the contracts that the generator wrote, built
 * the three ways that the distribution page documents: from a repository, from Maven Local and from an included build of this repository.
 * The snippets of the guide are tagged regions of the files that these scenarios build.
 */
class CodegenApplicationSampleTest {

    private static final String SAMPLE = "codegen-application";
    private static final String PLACEHOLDER_VERSION = "1.0.0-SNAPSHOT";
    private static final String PLACEHOLDER_PLATFORM = "5.2.10";
    private static final String GITHUB_PACKAGES = "uri(\"https://maven.pkg.github.com/tailrocks/micronaut-graphql-tools\")";
    private static final String INCLUDED = "includeBuild(\"../micronaut-graphql-tools\")";

    @Test
    void theApplicationBuildsFromARepository() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "repository");
        Path settings = sample.file("settings.gradle.kts");
        Files.removeTagged(settings, "credentials");
        Files.removeTagged(settings, "library-credentials");
        Files.write(settings, Files.read(settings).replace(GITHUB_PACKAGES, "uri(\"" + Environment.REPOSITORY.toUri() + "\")"));
        pin(sample);

        assertRuns(sample, "repository");
    }

    @Test
    void theApplicationBuildsFromMavenLocal() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "maven-local");
        useSettings(sample, "maven-local");
        pin(sample);
        Path mavenLocal = Environment.WORK.resolve("gradle").resolve(SAMPLE).resolve("maven-local").resolve("maven-repository");
        Files.copyTree(Environment.REPOSITORY, mavenLocal);

        assertRuns(sample.withArguments("-Dmaven.repo.local=" + mavenLocal), "maven-local");
    }

    @Test
    void theApplicationBuildsFromAnIncludedBuild() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "included-build");
        useSettings(sample, "included-build");
        Path root = Environment.SAMPLES.getParent().getParent();
        Path settings = sample.file("settings.gradle.kts");
        Files.write(settings, Files.read(settings).replace(INCLUDED, "includeBuild(\"" + root.toString().replace('\\', '/') + "\")"));
        pin(sample);
        requireTheCoreFloor(sample);

        BuildResult built = assertRuns(sample, "included-build");

        assertTrue(built.getOutput().contains("Task :micronaut-graphql-tools-codegen:") || built.getOutput().contains(":micronaut-graphql-tools:"),
                "the library was built from the included checkout:\n" + built.getOutput());
    }

    @Test
    void theGroovyDslBuildsTheSameApplication() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "groovy-dsl");
        Files.deleteTree(sample.file("build.gradle.kts"));
        Files.write(sample.file("build.gradle"), Files.read(sample.file("modes/groovy-dsl/build.gradle.groovy")));
        Files.deleteTree(sample.file("settings.gradle.kts"));
        Files.write(sample.file("settings.gradle"), Files.read(sample.file("modes/groovy-dsl/settings.gradle.groovy")));
        pin(sample);
        Path mavenLocal = Environment.WORK.resolve("gradle").resolve(SAMPLE).resolve("groovy-dsl").resolve("maven-repository");
        Files.copyTree(Environment.REPOSITORY, mavenLocal);

        assertRuns(sample.withArguments("-Dmaven.repo.local=" + mavenLocal), "groovy-dsl");
    }

    private static BuildResult assertRuns(GradleSample sample, String mode) {
        BuildResult built = sample.build(":run");

        TaskOutcome generated = GradleSample.outcome(built, ":generateGraphQL");
        assertTrue(generated == TaskOutcome.SUCCESS || generated == TaskOutcome.FROM_CACHE, "the generation ran or came from the build cache: " + generated);
        assertTrue(java.nio.file.Files.exists(sample.file("build/generated/sources/graphqlTools/main/example/generated/resolver/BookQueryResolver.java")),
                "the generator wrote the contract of Query.book");
        assertTrue(built.getOutput().contains("errors: []"), built.getOutput());
        assertTrue(built.getOutput().contains("data: {book={id=7, title=Title 7, genre=FICTION}, books=[{id=1}]}"),
                "a query reaches the resolvers that implement the generated contracts:\n" + built.getOutput());
        Report.record("codegen-application builds from " + mode + " and answers a query");
        return built;
    }

    /**
     * The published modules require the floor of the core line in their metadata (#1505), which an included build does not read: it
     * consumes the project variants, whose io.micronaut dependencies carry no version, so the platform of the application decides the
     * core. The bean definitions that the library's processor generated call an API of the floor, so the application on an older
     * platform needs the core at the floor, as a published module would make it.
     */
    private static void requireTheCoreFloor(GradleSample sample) {
        Path build = sample.file("build.gradle.kts");
        Files.write(build, Files.read(build) + "\ndependencies {\n    implementation(platform(\"io.micronaut:micronaut-core-bom:"
                + Environment.MICRONAUT_CORE_FLOOR + "\"))\n}\n");
    }

    private static void useSettings(GradleSample sample, String mode) {
        Files.write(sample.file("settings.gradle.kts"), Files.read(sample.file("modes/" + mode + ".settings.gradle.kts")));
    }

    /** The files carry the placeholders that the guide shows; the build uses the versions of this build. */
    private static void pin(GradleSample sample) {
        for (String name : new String[] {"settings.gradle.kts", "settings.gradle", "build.gradle.kts", "build.gradle"}) {
            Path file = sample.file(name);
            if (java.nio.file.Files.exists(file)) {
                Files.write(file, Files.read(file).replace(PLACEHOLDER_VERSION, Environment.GRAPHQL_TOOLS_VERSION)
                        .replace(PLACEHOLDER_PLATFORM, Environment.MICRONAUT_PLATFORM));
            }
        }
    }
}
