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

/** Consumer builds that verify Java, Kotlin KSP and Groovy output after compilation. */
class PostCompileGradleSampleTest {

    private static final String MANIFEST = "build/reports/graphql-tools/binding.manifest";

    @Test
    void verifierRejectsAnotherVersionOnTheRuntimeClasspath() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification("java-gradle", "postcompile-runtime-version")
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
        assertTrue(failed.getOutput().contains("gradle dependencyInsight --configuration runtimeClasspath --dependency micronaut-graphql-tools-scalars"),
                failed.getOutput());
        assertFalse(java.nio.file.Files.exists(sample.file(MANIFEST)), failed.getOutput());

        BuildResult reused = sample.buildAndFail("verifyGraphQL");
        assertTrue(reused.getOutput().contains("Configuration cache entry reused."), reused.getOutput());
        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(reused, ":verifyGraphQL"), reused.getOutput());
        assertTrue(reused.getOutput().contains("runtimeClasspath: micronaut-graphql-tools-scalars 9.9.9"), reused.getOutput());
    }

    @Test
    void verifierAlsoRejectsAnotherGeneratorVersion() {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification("java-gradle", "postcompile-generator-version");
        GradlePluginConsumerTest.publishEmptyArtifact(sample.file("mismatched-repository"), "micronaut-graphql-tools-codegen", "9.9.9");
        sample.withRepositoryForTheGroup("maven(url = uri(\"mismatched-repository\"))");
        Files.replace(sample.file("build.gradle.kts"), "dependencies {\n",
                "dependencies {\n    add(\"graphqlToolsCodegen\", \"io.micronaut.graphql.tools:micronaut-graphql-tools-codegen:9.9.9\")\n");

        BuildResult failed = sample.buildAndFail("verifyGraphQL");

        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":verifyGraphQL"), failed.getOutput());
        assertTrue(failed.getTasks().stream().noneMatch(task -> task.getPath().contains("generateGraphQL")), failed.getOutput());
        assertTrue(failed.getOutput().contains("graphqlToolsCodegenClasspath: micronaut-graphql-tools-codegen 9.9.9"), failed.getOutput());
    }

    @Test
    void verifiesJavaOutputAfterCompilation() {
        assertVerified("java-gradle", ":compileJava");
    }

    @Test
    void verifiesKspKotlinOutputAfterCompilation() {
        assertVerified("kotlin-ksp", ":compileKotlin");
    }

    @Test
    void verifiesGroovyOutputAfterCompilation() {
        assertVerified("groovy-gradle", ":compileGroovy");
    }

    @Test
    void reportsWhenTheApplicationProvidesItsOwnSchema() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification("java-gradle", "postcompile-custom-schema");
        java.nio.file.Files.writeString(sample.file("src/main/java/example/CustomSchemaFactory.java"), """
                package example;

                import graphql.Scalars;
                import graphql.schema.GraphQLFieldDefinition;
                import graphql.schema.GraphQLObjectType;
                import graphql.schema.GraphQLSchema;
                import io.micronaut.context.annotation.Factory;
                import io.micronaut.context.annotation.Primary;
                import jakarta.inject.Singleton;

                @Factory
                public final class CustomSchemaFactory {
                    @Singleton
                    @Primary
                    GraphQLSchema graphQLSchema() {
                        GraphQLObjectType query = GraphQLObjectType.newObject().name("Query")
                                .field(GraphQLFieldDefinition.newFieldDefinition().name("value")
                                        .type(Scalars.GraphQLString).dataFetcher(environment -> "value").build())
                                .build();
                        return GraphQLSchema.newSchema().query(query).build();
                    }
                }
                """);
        java.nio.file.Files.writeString(sample.file("src/main/java/example/StartupRecorder.java"), """
                package example;

                import io.micronaut.context.event.ApplicationEventListener;
                import io.micronaut.context.event.StartupEvent;
                import io.micronaut.core.annotation.Order;
                import jakarta.inject.Singleton;

                import java.io.IOException;
                import java.io.UncheckedIOException;
                import java.nio.file.Files;
                import java.nio.file.Path;
                import java.nio.file.StandardOpenOption;

                @Order(-100)
                @Singleton
                public final class StartupRecorder implements ApplicationEventListener<StartupEvent> {
                    @Override
                    public void onApplicationEvent(StartupEvent event) {
                        Path file = Path.of("build/startup-events.txt");
                        try {
                            Files.writeString(file, "started\\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    }
                }
                """);

        BuildResult built = sample.build("verifyGraphQL");

        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":verifyGraphQL"), built.getOutput());
        assertTrue(built.getOutput().contains("GraphQL post-compile verification skipped:"), built.getOutput());
        assertFalse(java.nio.file.Files.exists(sample.file(MANIFEST)),
                "an application-owned schema has no library binding manifest");
        assertEquals(1, java.nio.file.Files.readAllLines(sample.file("build/startup-events.txt")).size(),
                "post-compile verification must start the application only once");
    }

    @Test
    void warningFindingsStayInTheManifestAndBuildOutput() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification("java-gradle", "postcompile-warning");
        Path schema = sample.file(Expect.SCHEMA);
        java.nio.file.Files.writeString(schema, java.nio.file.Files.readString(schema)
                + "\ntype Unreachable {\n  label: String\n}\n");
        java.nio.file.Files.createDirectories(sample.file("src/main/resources"));
        java.nio.file.Files.writeString(sample.file("src/main/resources/application.properties"),
                "micronaut.graphql.tools.checks.unreachable-type=warn\n");

        BuildResult built = sample.build("verifyGraphQL");

        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":verifyGraphQL"), built.getOutput());
        assertTrue(built.getOutput().contains("!unreachable-type Unreachable"), built.getOutput());
        assertTrue(Files.read(sample.file(MANIFEST)).contains("!unreachable-type Unreachable"), built.getOutput());
    }

    @Test
    void aWholeSchemaFailureFailsAndRemovesThePreviousManifest() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification("java-gradle", "postcompile-failure");
        BuildResult first = sample.build("verifyGraphQL");
        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(first, ":verifyGraphQL"), first.getOutput());
        assertTrue(java.nio.file.Files.isRegularFile(sample.file(MANIFEST)), first.getOutput());

        Path schema = sample.file(Expect.SCHEMA);
        java.nio.file.Files.writeString(schema, java.nio.file.Files.readString(schema)
                + "\ntype Unreachable {\n  label: String\n}\n");
        BuildResult failed = sample.buildAndFail("verifyGraphQL");

        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":verifyGraphQL"));
        assertTrue(failed.getOutput().contains("[unreachable-type]"), failed.getOutput());
        assertTrue(failed.getOutput().contains("Unreachable (type)"), failed.getOutput());
        assertFalse(java.nio.file.Files.exists(sample.file(MANIFEST)),
                "a failed schema verification must not leave the successful manifest from the previous run");
    }

    @Test
    void unavailableJavaLauncherRemovesThePreviousManifest() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification(
                "java-gradle", "postcompile-unavailable-launcher").withArguments("--configuration-cache");
        Path manifest = sample.file(MANIFEST);
        assertFalse(java.nio.file.Files.exists(manifest));
        java.nio.file.Files.writeString(sample.file("gradle.properties"),
                "org.gradle.java.installations.auto-download=false\n", java.nio.file.StandardOpenOption.APPEND);

        BuildResult first = sample.build("verifyGraphQL");
        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(first, ":verifyGraphQL"), first.getOutput());
        assertTrue(java.nio.file.Files.isRegularFile(manifest), first.getOutput());

        java.nio.file.Files.writeString(sample.file("build.gradle.kts"), """

                tasks.named<io.micronaut.graphql.tools.gradle.VerifyGraphQLTask>("verifyGraphQL") {
                    javaLanguageVersion.set(99)
                }
                """, java.nio.file.StandardOpenOption.APPEND);

        BuildResult failed = sample.buildAndFail("verifyGraphQL");
        assertTrue(failed.getOutput().contains("languageVersion=99"), failed.getOutput());
        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":verifyGraphQL"), failed.getOutput());
        assertFalse(java.nio.file.Files.exists(manifest),
                "an unavailable verifier launcher must not leave the successful manifest from the previous run");

        java.nio.file.Files.writeString(manifest, "configuration-cache marker");
        BuildResult reused = sample.buildAndFail("verifyGraphQL");
        assertTrue(reused.getOutput().contains("Configuration cache entry reused."), reused.getOutput());
        assertTrue(reused.getOutput().contains("languageVersion=99"), reused.getOutput());
        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(reused, ":verifyGraphQL"), reused.getOutput());
        assertFalse(java.nio.file.Files.exists(manifest),
                "an unavailable verifier launcher must keep the previous manifest removed on a configuration-cache hit");
    }

    @Test
    void lazyGraphQLBuilderCustomizerFailureRemovesTheStagedManifest() throws Exception {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification(
                "java-gradle", "postcompile-lazy-customizer-failure");
        java.nio.file.Files.createDirectories(sample.file("src/main/resources"));
        java.nio.file.Files.writeString(sample.file("src/main/resources/application.properties"),
                "micronaut.graphql.tools.eager-init=false\n");
        java.nio.file.Files.writeString(sample.file("src/main/java/example/FailingGraphQLCustomizer.java"), """
                package example;

                import graphql.GraphQL;
                import io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer;
                import jakarta.inject.Singleton;

                @Singleton
                public final class FailingGraphQLCustomizer implements GraphQLBuilderCustomizer {
                    @Override
                    public void customize(GraphQL.Builder builder) {
                        throw new IllegalStateException("custom builder rejected");
                    }
                }
                """);

        BuildResult failed = sample.buildAndFail("verifyGraphQL");

        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":verifyGraphQL"));
        assertTrue(failed.getOutput().contains("custom builder rejected"), failed.getOutput());
        assertFalse(java.nio.file.Files.exists(sample.file(MANIFEST)),
                "a failed GraphQL builder customization must not leave a report");
        try (var entries = java.nio.file.Files.list(sample.file("build/reports/graphql-tools"))) {
            assertFalse(entries.anyMatch(path -> path.getFileName().toString().startsWith("graphql-tools-binding-")),
                    "a failed GraphQL builder customization must not leave a staged report");
        }
    }

    private static void assertVerified(String project, String compileTask) {
        GradleSample sample = GradleSample.copyOfForPostCompileVerification(project, "postcompile-verification");
        BuildResult built = sample.build("verifyGraphQL");

        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, compileTask), built.getOutput());
        assertEquals(TaskOutcome.SUCCESS, GradleSample.outcome(built, ":verifyGraphQL"), built.getOutput());
        Path manifest = sample.file(MANIFEST);
        assertTrue(java.nio.file.Files.isRegularFile(manifest), built.getOutput());
        String content = Files.read(manifest);
        assertTrue(content.startsWith("# graphql-binding-manifest 2\n"), content);
        assertTrue(content.contains("Query.book("), content);
        Report.record(project + ": post-compile binding manifest written after " + compileTask);
    }
}
