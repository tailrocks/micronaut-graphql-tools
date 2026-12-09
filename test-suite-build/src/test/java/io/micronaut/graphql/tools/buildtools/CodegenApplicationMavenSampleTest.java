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

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sample application of the guide with the Maven plugin: the plugin and the library come from the repository of this build. */
class CodegenApplicationMavenSampleTest {

    @Test
    void theApplicationGeneratesCompilesAndAnswersAQuery() {
        MavenSample sample = MavenSample.copyOf("codegen-application-maven", "run");

        String executable = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("windows")
                ? "java.exe" : "java";
        String javaExecutable = java.nio.file.Path.of(System.getProperty("java.home"), "bin", executable).toString();
        MavenSample.Result built = sample.run("verify",
                "-Dmicronaut.graphql.tools.verify.java-executable=" + javaExecutable, "exec:java");

        assertEquals(0, built.exitCode(), built.output());
        assertTrue(java.nio.file.Files.isRegularFile(sample.file(
                "target/generated-sources/graphql-tools/java/example/generated/resolver/BookQueryResolver.java")),
                "the goal wrote the contract of Query.book:\n" + built.output());
        assertTrue(built.output().contains("errors: []"), built.output());
        assertTrue(built.output().contains("data: {book={id=7, title=Title 7, genre=FICTION}, books=[{id=1}]}"),
                "a query reaches the resolvers that implement the generated contracts:\n" + built.output());
        assertTrue(java.nio.file.Files.isRegularFile(sample.file("target/reports/graphql-tools/binding.manifest")),
                "the post-compile goal wrote the binding manifest:\n" + built.output());
        Report.record("codegen-application-maven generates with the Maven plugin from the repository and answers a query");
    }

    @Test
    void packageIncludesOnlyTheExpectedBindingIndexWhenMappingsAreDisabled() throws IOException {
        MavenSample sample = MavenSample.copyOf("codegen-application-maven", "binding-index-package");
        Files.writeString(sample.file("src/main/resources/ordinary.txt"), "ordinary project resource\n");

        MavenSample.Result built = sample.run(
                "-Dmicronaut.graphql.tools.codegen.generate.binding.index=true",
                "-Dmicronaut.graphql.tools.codegen.publish.type.mappings=false",
                "package");

        assertEquals(0, built.exitCode(), built.output());
        String artifact = "target/codegen-application-maven-0.1.jar";
        try (JarFile jar = new JarFile(sample.file(artifact).toFile())) {
            List<String> entries = jar.stream().map(entry -> entry.getName()).toList();
            assertTrue(entries.contains("META-INF/micronaut-graphql-tools/binding-index/example/generated/resolver/binding-index.expected"),
                    "the package contains the generated expected binding index: " + entries);
            assertEquals(1, entries.stream().filter("ordinary.txt"::equals).count(),
                    "index filtering preserves each ordinary project resource once: " + entries);
            assertFalse(entries.contains("META-INF/micronaut-graphql-tools/type-mappings.properties"),
                    "disabled type mappings are not packaged: " + entries);
            assertFalse(entries.contains("META-INF/micronaut-graphql-tools/codegen.properties"),
                    "the type-mapping version stamp is not packaged: " + entries);
        }
        Report.record("the Maven plugin packages the generated binding index without mappings or their version stamp");
    }

    @Test
    void aConfiguredMissingVerifierExecutableFailsWithoutWritingAManifest() throws Exception {
        MavenSample sample = MavenSample.copyOf("codegen-application-maven", "postcompile-missing-java");
        String missingExecutable = sample.file("missing-java").toString();

        MavenSample.Result failed = sample.run("verify",
                "-Dmicronaut.graphql.tools.verify.java-executable=" + missingExecutable);

        assertTrue(failed.exitCode() != 0, failed.output());
        assertTrue(failed.output().contains("The configured Java executable was not found at " + missingExecutable),
                failed.output());
        assertTrue(!java.nio.file.Files.exists(sample.file("target/reports/graphql-tools/binding.manifest")),
                "a missing configured verifier executable must not leave a report");
        try (var entries = java.nio.file.Files.list(sample.file("target/reports/graphql-tools"))) {
            assertTrue(entries.noneMatch(path -> path.getFileName().toString().startsWith("graphql-tools-binding-")),
                    "a missing configured verifier executable must not leave a staging directory");
        }
    }

    @Test
    void aWholeSchemaFailureFailsAndRemovesThePreviousManifest() throws Exception {
        MavenSample sample = MavenSample.copyOf("codegen-application-maven", "postcompile-failure");
        MavenSample.Result first = sample.run("verify");
        assertEquals(0, first.exitCode(), first.output());
        assertTrue(java.nio.file.Files.isRegularFile(sample.file("target/reports/graphql-tools/binding.manifest")), first.output());

        java.nio.file.Path schema = sample.file("src/main/resources/graphql/schema.graphqls");
        java.nio.file.Files.writeString(schema, java.nio.file.Files.readString(schema)
                + "\ntype Unreachable {\n  label: String\n}\n");
        MavenSample.Result failed = sample.run("verify");

        assertTrue(failed.exitCode() != 0, failed.output());
        assertTrue(failed.output().contains("[unreachable-type]"), failed.output());
        assertTrue(failed.output().contains("Unreachable (type)"), failed.output());
        assertTrue(!java.nio.file.Files.exists(sample.file("target/reports/graphql-tools/binding.manifest")),
                "a failed schema verification must not leave the successful manifest from the previous run");
        try (var entries = java.nio.file.Files.list(sample.file("target/reports/graphql-tools"))) {
            assertTrue(entries.noneMatch(path -> path.getFileName().toString().startsWith("graphql-tools-binding-")),
                    "a failed schema verification must not leave a staged manifest");
        }
    }

    @Test
    void reportsWhenTheApplicationProvidesItsOwnSchema() throws Exception {
        MavenSample sample = MavenSample.copyOf("codegen-application-maven", "postcompile-custom-schema");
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

        MavenSample.Result built = sample.run("verify");

        assertEquals(0, built.exitCode(), built.output());
        assertTrue(built.output().contains("GraphQL post-compile verification skipped:"), built.output());
        assertTrue(!java.nio.file.Files.exists(sample.file("target/reports/graphql-tools/binding.manifest")),
                "an application-owned schema has no library binding manifest");
    }
}
