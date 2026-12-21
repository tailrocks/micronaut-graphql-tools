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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The download task of the guide, as a consumer applies it: with a local endpoint it writes the SDL into the schema directory of the
 * client spec, the generation reads it, a build that does not name the task never asks the server, and a failed download fails the
 * build without the header value. The Groovy DSL variant of the snippet runs the same build.
 */
class GradlePluginDownloadSampleTest {

    private static final String SAMPLE = "gradle-plugin-download";
    private static final String SCHEMA = "src/main/graphql/remote/remote-schema.graphqls";
    private static final String GENERATED = "build/generated/sources/graphqlTools/main/example/remote/";
    private static final String TOKEN = "sample-token-5b1c";

    @Test
    void theTaskWritesTheSchemaAndTheGenerationReadsIt() {
        try (IntrospectionServer server = new IntrospectionServer()) {
            GradleSample sample = GradleSample.copyOf(SAMPLE, "kotlin-dsl");

            BuildResult withoutDownload = sample.buildAndFail("generateGraphQL");
            assertTrue(server.requests().isEmpty(), "a build that does not name the task asks no server");
            assertFalse(java.nio.file.Files.exists(sample.file(SCHEMA)), withoutDownload.getOutput());

            BuildResult built = download(sample, server, "downloadGraphQLSchema", "generateGraphQL");

            assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":downloadGraphQLSchema"), built.getOutput());
            assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":generateGraphQL"), built.getOutput());
            String sdl = Files.read(sample.file(SCHEMA));
            assertTrue(sdl.contains("type Book {\n  author: Author\n  id: ID!\n  title: String!\n}"), sdl);
            assertTrue(java.nio.file.Files.isDirectory(sample.file(GENERATED)), "the client of the downloaded schema was generated");
            assertEquals(1, server.requests().size());
            assertEquals("Bearer " + TOKEN, server.requests().get(0).get("authorization"));
            assertFalse(built.getOutput().contains(TOKEN), "no output shows the header value:\n" + built.getOutput());

            BuildResult offline = sample.withArguments("-PschemaToken=" + TOKEN).build("generateGraphQL");
            assertEquals(TaskOutcome.UP_TO_DATE, GradleSample.outcome(offline, ":generateGraphQL"), offline.getOutput());
            assertEquals(1, server.requests().size(), "the committed file builds offline");
            Report.record("gradle-plugin-download writes the SDL of a local endpoint, generates the client from it, and a build without the task asks no server");
        }
    }

    @Test
    void aFailedDownloadFailsTheBuildAndShowsNoHeaderValue() {
        try (IntrospectionServer server = new IntrospectionServer()) {
            server.answer(500, "upstream exploded");
            GradleSample sample = GradleSample.copyOf(SAMPLE, "failure");

            BuildResult failed = sample.withArguments("--configuration-cache", "-PschemaEndpoint=" + server.url(), "-PschemaToken=" + TOKEN)
                    .buildAndFail("downloadGraphQLSchema");

            assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":downloadGraphQLSchema"), failed.getOutput());
            assertTrue(failed.getOutput().contains("answered with HTTP status 500 (content type application/json; the response body is omitted because the request carried credentials)"), failed.getOutput());
            assertFalse(failed.getOutput().contains("upstream exploded"), failed.getOutput());
            assertFalse(failed.getOutput().contains(TOKEN), failed.getOutput());
            assertFalse(java.nio.file.Files.exists(sample.file(SCHEMA)));
        }
    }

    @Test
    void theSnippetBuildsInTheGroovyDsl() {
        try (IntrospectionServer server = new IntrospectionServer()) {
            GradleSample sample = GradleSample.copyOf(SAMPLE, "groovy-dsl");
            overlay(sample);

            BuildResult built = download(sample, server, "downloadGraphQLSchema", "generateGraphQL");

            assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":downloadGraphQLSchema"), built.getOutput());
            assertTrue(Files.read(sample.file(SCHEMA)).contains("type Book {"));
            assertTrue(java.nio.file.Files.isDirectory(sample.file(GENERATED)));
            assertEquals("Bearer " + TOKEN, server.requests().get(0).get("authorization"));
            Report.record("gradle-plugin-download builds the download snippet in the Groovy DSL");
        }
    }

    private static BuildResult download(GradleSample sample, IntrospectionServer server, String... tasks) {
        return sample.withArguments("--configuration-cache", "-PschemaEndpoint=" + server.url(), "-PschemaToken=" + TOKEN).build(tasks);
    }

    /** Replaces the Kotlin DSL scripts of the copy with the Groovy DSL scripts of {@code modes/groovy-dsl}, named as Gradle expects. */
    private static void overlay(GradleSample sample) {
        Path root = sample.dir();
        try (Stream<Path> files = java.nio.file.Files.walk(root)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".gradle.kts")).toList()) {
                java.nio.file.Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Files.write(sample.file("build.gradle"), Files.read(sample.file("modes/groovy-dsl/build.gradle.groovy")));
        Files.write(sample.file("settings.gradle"), Files.read(sample.file("modes/groovy-dsl/settings.gradle.groovy")));
    }
}
