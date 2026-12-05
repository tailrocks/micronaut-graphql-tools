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
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A consumer that has nothing from this build but the repository it publishes to: it applies the plugin by its marker, and Gradle
 * resolves the generator, the processor, the client library and the BOM from that repository. Every GraphQL tools artifact must
 * resolve to one version, and one that does not fails the build with a message that names both versions.
 */
class GradlePluginConsumerTest {

    private static final String SAMPLE = "gradle-plugin-client";
    private static final String GROUP_PATH = "io/micronaut/graphql/tools";
    private static final String OTHER_VERSION = "9.9.9";
    private static final Pattern TOOLS = Pattern.compile("^TOOLS (\\S+) (\\S+) (\\S+)$", Pattern.MULTILINE);

    @Test
    void aCleanConsumerResolvesOneVersionAndCompilesTheGeneratedClient() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "resolve");

        BuildResult built = sample.build(":compileJava", ":toolsVersions");

        assertTrue(ranOrRestored(GradleSample.outcome(built, ":generateGraphQL")), "generateGraphQL ran or came from the build cache");
        assertTrue(ranOrRestored(GradleSample.outcome(built, ":compileJava")), "compileJava ran or came from the build cache");
        assertTrue(java.nio.file.Files.exists(sample.file("build/generated/sources/graphqlTools/main/example/catalog/model/Books.java")),
                "the generator wrote the client model");
        assertTrue(java.nio.file.Files.exists(sample.file("build/classes/java/main/example/catalog/model/Books.class")),
                "the project compiled the generated client model");

        assertTrue(java.nio.file.Files.exists(sample.file("build/classes/java/main/example/legacy/model/BooksQuery$Data.class")),
                "the second spec generated the legacy style into its own package, and the project compiled it");
        assertTrue(java.nio.file.Files.exists(sample.file("build/generated/sources/graphqlTools/legacy/example/legacy/model/BooksQuery.java")),
                "the legacy spec has its own output directory");

        TreeSet<String> resolved = new TreeSet<>();
        Matcher matcher = TOOLS.matcher(built.getOutput());
        while (matcher.find()) {
            assertEquals(Environment.GRAPHQL_TOOLS_VERSION, matcher.group(3),
                    matcher.group(2) + " on " + matcher.group(1) + " resolves to the version of the plugin");
            resolved.add(matcher.group(1) + " " + matcher.group(2));
        }
        List<String> expected = List.of("graphqlToolsCodegenClasspath micronaut-graphql-tools-codegen",
                "compileClasspath micronaut-graphql-tools-client", "compileClasspath micronaut-graphql-tools",
                "annotationProcessor micronaut-graphql-tools-processor");
        assertTrue(resolved.containsAll(expected), "the build resolved the generator, the client library, the runtime and the processor: " + resolved);
        Report.record("gradle-plugin-consumer resolves " + String.join(", ", resolved) + " at " + Environment.GRAPHQL_TOOLS_VERSION);
    }

    @Test
    void duplicateTypesMergeLetsIdenticalDefinitionsOfOneTypeAcrossFilesPass() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "merge");
        String schema = Files.read(sample.file("src/main/graphql/catalog/schema.graphqls"));
        Files.write(sample.file("src/main/graphql/catalog/copy.graphqls"), schema.substring(schema.indexOf("type Book")));

        BuildResult failed = sample.buildAndFail(":generateGraphQL");

        assertTrue(failed.getOutput().contains("[duplicate-definition]"), failed.getOutput());

        Files.replace(sample.file("build.gradle.kts"), "        mode = Mode.CLIENT",
                "        mode = Mode.CLIENT\n        duplicateTypes = io.micronaut.graphql.tools.gradle.options.DuplicateTypes.MERGE");
        BuildResult built = sample.build(":generateGraphQL");

        assertTrue(ranOrRestored(GradleSample.outcome(built, ":generateGraphQL")), built.getOutput());
        assertTrue(java.nio.file.Files.exists(sample.file("build/generated/sources/graphqlTools/main/example/catalog/model/Books.java")), built.getOutput());
    }

    @Test
    void theProcessorReadsTheSchemaDirectoriesOfTheSpecMain() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "main-schema-dirs");
        Files.write(sample.file("src/main/graphql/broken/broken.graphqls"), "type Query {\n  broken: \n");
        Files.replace(sample.file("build.gradle.kts"), "        packageName = \"example.catalog\"\n        schemaDirs.from(\"src/main/graphql/catalog\")",
                "        enabled = false\n        packageName = \"example.catalog\"\n        schemaDirs.from(\"src/main/graphql/broken\")");

        BuildResult failed = sample.buildAndFail(":compileJava");

        assertTrue(failed.getOutput().contains("broken.graphqls"), "the diagnostic names the schema of the spec main: " + failed.getOutput());
        assertTrue(!failed.getOutput().contains("src/main/resources/graphql"), "the default directory is not read: " + failed.getOutput());
    }

    @Test
    void theKspProcessorReadsTheMainSchemaDirectoryRelativeToItsModule() {
        GradleSample sample = GradleSample.copyOf("kotlin-ksp", "main-schema-dirs");
        Path module = sample.dir().resolve("resolver");
        try {
            java.nio.file.Files.createDirectories(module);
            java.nio.file.Files.move(sample.file("build.gradle.kts"), module.resolve("build.gradle.kts"));
            java.nio.file.Files.move(sample.file("src"), module.resolve("src"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Files.replace(sample.file("settings.gradle.kts"),
                "    repositories {\n        gradlePluginPortal()",
                "    repositories {\n"
                        + "        maven(url = providers.gradleProperty(\"graphqlToolsRepository\").get())\n"
                        + "        gradlePluginPortal()");
        Files.replace(sample.file("settings.gradle.kts"),
                "        id(\"io.micronaut.library\") version providers.gradleProperty(\"micronautGradlePluginVersion\").get()\n",
                "        id(\"io.micronaut.library\") version providers.gradleProperty(\"micronautGradlePluginVersion\").get()\n"
                        + "        id(\"io.micronaut.graphql.tools\") version providers.gradleProperty(\"graphqlToolsVersion\").get()\n");
        Files.write(sample.file("settings.gradle.kts"), Files.read(sample.file("settings.gradle.kts")) + "\ninclude(\":resolver\")\n");
        Files.replace(module.resolve("build.gradle.kts"),
                "    id(\"io.micronaut.library\")\n",
                "    id(\"io.micronaut.library\")\n    id(\"io.micronaut.graphql.tools\")\n");
        Files.removeTagged(module.resolve("build.gradle.kts"), "schema-dirs");
        Files.removeTagged(module.resolve("build.gradle.kts"), "client-dirs");
        Files.deleteTree(module.resolve("src/main/resources/graphql"));
        Files.write(module.resolve("src/main/graphql/custom/schema.graphqls"), """
                type Query {
                  book(id: ID!): Book
                }

                type Book {
                  id: ID!
                  title: String!
                }
                """);
        Files.write(module.resolve("build.gradle.kts"), Files.read(module.resolve("build.gradle.kts")) + """

                graphqlTools {
                    addRuntimeDependency = false
                    codegen {
                        enabled = false
                        schemaDirs.from("src/main/graphql/custom")
                    }
                }
                """);

        BuildResult failed = sample.buildAndFail(":resolver:compileKotlin");

        assertTrue(failed.getOutput().contains("[unbound-resolver-method]"), failed.getOutput());
        assertTrue(failed.getOutput().contains("BookQuery#books"), failed.getOutput());
    }

    @Test
    void aDeprecatedRequiredInputPassesTheCheckOfTheGeneratedInterfaceWhenTheProcessorAllowsItToo() {
        GradleSample sample = generatedInterfaceWithDeprecatedRequiredInput("deprecated-required-allowed", true);

        BuildResult built = sample.build(":compileJava");

        assertTrue(ranOrRestored(GradleSample.outcome(built, ":compileJava")), built.getOutput());
        assertTrue(java.nio.file.Files.exists(sample.file("build/classes/java/main/example/catalog/CatalogClient.class")),
                "the project compiled the generated interface");
        assertTrue(built.getOutput().contains("the required input 'Filter.title'") && built.getOutput().contains("is deprecated"),
                "the processor warns with the input: " + built.getOutput());
    }

    @Test
    void aDeprecatedRequiredInputStillFailsTheCheckOfTheGeneratedInterfaceByDefault() {
        GradleSample sample = generatedInterfaceWithDeprecatedRequiredInput("deprecated-required-default", false);

        BuildResult failed = sample.buildAndFail(":compileJava");

        assertTrue(ranOrRestored(GradleSample.outcome(failed, ":generateGraphQL")), "the generator allowed the input: " + failed.getOutput());
        assertTrue(failed.getOutput().contains("[client-schema-invalid]"), failed.getOutput());
        assertTrue(failed.getOutput().contains("Filter.title"), "the message names the input: " + failed.getOutput());
    }

    /** The consumer with a generated interface, a schema with a deprecated required input that the generator allows, and the client directories for the processor. */
    private static GradleSample generatedInterfaceWithDeprecatedRequiredInput(String scenario, boolean processorAllows) {
        GradleSample sample = GradleSample.copyOf(SAMPLE, scenario);
        Files.write(sample.file("src/main/graphql/catalog/schema.graphqls"), """
                type Query {
                  books: [Book!]!
                  search(filter: Filter!): [Book!]!
                }

                input Filter {
                  title: String! @deprecated(reason: "use id")
                  id: ID
                }

                type Book {
                  id: ID!
                  title: String!
                }
                """);
        Files.replace(sample.file("build.gradle.kts"), "        mode = Mode.CLIENT\n        packageName = \"example.catalog\"",
                "        mode = Mode.CLIENT\n        client {\n            generateInterface = true\n            interfaceName = \"CatalogClient\"\n"
                        + "            deprecatedRequiredInputs = io.micronaut.graphql.tools.gradle.options.client.DeprecatedRequiredInputs.ALLOW\n        }\n"
                        + "        packageName = \"example.catalog\"");
        Files.replace(sample.file("build.gradle.kts"), "            style = ClientStyle.APOLLO_LEGACY",
                "            style = ClientStyle.APOLLO_LEGACY\n"
                        + "            deprecatedRequiredInputs = io.micronaut.graphql.tools.gradle.options.client.DeprecatedRequiredInputs.ALLOW");
        String option = processorAllows ? "\"-Amicronaut.graphql.tools.processor.client.deprecated.required.inputs=allow\", " : "";
        Files.write(sample.file("build.gradle.kts"), Files.read(sample.file("build.gradle.kts"))
                + "\ntasks.withType<JavaCompile>().configureEach {\n    options.compilerArgs.addAll(listOf(" + option
                + "\"-Amicronaut.graphql.tools.processor.client.dirs=\" + file(\"src/main/graphql\").absolutePath))\n}\n");
        return sample;
    }

    private static boolean ranOrRestored(TaskOutcome outcome) {
        return outcome == TaskOutcome.SUCCESS || outcome == TaskOutcome.FROM_CACHE;
    }

    @Test
    void kotlinDslClientOfAnotherVersionFailsOnTheCompileClasspath() {
        GradleSample sample = consumerWithOtherVersionOf("kotlin-client", "micronaut-graphql-tools-client");
        Files.replace(sample.file("build.gradle.kts"), "    implementation(\"io.micronaut.serde:micronaut-serde-jackson\")",
                "    implementation(\"io.micronaut.serde:micronaut-serde-jackson\")\n"
                        + "    implementation(\"io.micronaut.graphql.tools:micronaut-graphql-tools-client:" + OTHER_VERSION + "\")");

        assertMismatch(sample.buildAndFail(":compileJava"), "compileClasspath", "micronaut-graphql-tools-client");
    }

    @Test
    void kotlinDslProcessorOfAnotherVersionFailsOnTheAnnotationProcessorPath() {
        GradleSample sample = consumerWithOtherVersionOf("kotlin-processor", "micronaut-graphql-tools-processor");
        Files.replace(sample.file("build.gradle.kts"), "    annotationProcessor(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor\")",
                "    annotationProcessor(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor:" + OTHER_VERSION + "\")");

        assertMismatch(sample.buildAndFail(":compileJava"), "annotationProcessor", "micronaut-graphql-tools-processor");
    }

    @Test
    void groovyDslClientOfAnotherVersionFailsOnTheCompileClasspath() {
        GradleSample sample = consumerWithOtherVersionOf("groovy-client", "micronaut-graphql-tools-client");
        writeGroovyConsumer(sample, "",
                "    implementation 'io.micronaut.graphql.tools:micronaut-graphql-tools-client:" + OTHER_VERSION + "'");

        assertMismatch(sample.buildAndFail(":compileJava"), "compileClasspath", "micronaut-graphql-tools-client");
    }

    @Test
    void groovyDslProcessorOfAnotherVersionFailsOnTheAnnotationProcessorPath() {
        GradleSample sample = consumerWithOtherVersionOf("groovy-processor", "micronaut-graphql-tools-processor");
        writeGroovyConsumer(sample, ":" + OTHER_VERSION, "");

        assertMismatch(sample.buildAndFail(":compileJava"), "annotationProcessor", "micronaut-graphql-tools-processor");
    }

    @Test
    void kotlinKspProcessorOfAnotherVersionFailsOnItsProcessorClasspath() {
        GradleSample sample = consumerWithOtherVersionOf("kotlin-ksp-generated", "ksp-processor", "micronaut-graphql-tools-processor");
        Files.replace(sample.file("build.gradle.kts"), "    ksp(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor\")",
                "    ksp(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor:" + OTHER_VERSION + "\")");

        assertMismatch(sample.buildAndFail(":generateGraphQL"), "kspKotlinProcessorClasspath", "micronaut-graphql-tools-processor");
    }

    @Test
    void kotlinKaptProcessorOfAnotherVersionFailsOnItsProcessorClasspath() {
        GradleSample sample = consumerWithOtherVersionOf("kotlin-kapt-generated", "kapt-processor", "micronaut-graphql-tools-processor");
        Files.replace(sample.file("build.gradle.kts"), "    kapt(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor\")",
                "    kapt(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor:" + OTHER_VERSION + "\")");

        assertMismatch(sample.buildAndFail(":generateGraphQL"), "kaptClasspath_kaptKotlin", "micronaut-graphql-tools-processor");
    }

    /** The consumer, built with a repository that holds the other version of one artifact and nothing else. */
    private static GradleSample consumerWithOtherVersionOf(String scenario, String artifact) {
        return consumerWithOtherVersionOf(SAMPLE, scenario, artifact);
    }

    /** A consumer sample, built with a repository that holds the other version of one artifact and nothing else. */
    private static GradleSample consumerWithOtherVersionOf(String sampleName, String scenario, String artifact) {
        Path repository = Environment.WORK.resolve("gradle").resolve(sampleName).resolve(scenario + "-repository");
        Files.deleteTree(repository);
        publishEmptyArtifact(repository, artifact, OTHER_VERSION);
        GradleSample sample = GradleSample.copyOf(sampleName, scenario);
        if (!Files.read(sample.file("settings.gradle.kts")).contains("extraRepository")) {
            Files.replace(sample.file("settings.gradle.kts"), "dependencyResolutionManagement {\n    repositories {\n        mavenCentral()",
                    "dependencyResolutionManagement {\n    repositories {\n"
                            + "        providers.gradleProperty(\"extraRepository\").orNull?.let { maven(url = it) }\n"
                            + "        mavenCentral()");
        }
        return sample.withArguments("-PextraRepository=" + repository.toUri());
    }

    /** The same consumer in the Groovy DSL: the build and the settings scripts of the Kotlin sample are replaced. */
    private static void writeGroovyConsumer(GradleSample sample, String processorVersionSuffix, String clientLine) {
        try {
            java.nio.file.Files.delete(sample.file("build.gradle.kts"));
            java.nio.file.Files.delete(sample.file("settings.gradle.kts"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Files.write(sample.file("settings.gradle"), GROOVY_SETTINGS);
        Files.write(sample.file("build.gradle"), GROOVY_BUILD.formatted(processorVersionSuffix, clientLine));
    }

    private static void assertMismatch(BuildResult failed, String configuration, String artifact) {
        assertEquals(TaskOutcome.FAILED, GradleSample.outcome(failed, ":generateGraphQL"));
        String output = failed.getOutput();
        assertTrue(output.contains("do not have one version. The plugin io.micronaut.graphql.tools is " + Environment.GRAPHQL_TOOLS_VERSION + ", but"),
                "the message names the version of the plugin: " + output);
        assertTrue(output.contains("\n  " + configuration + ": " + artifact + " " + OTHER_VERSION + "\n"),
                "the message names the configuration, the artifact and its version: " + output);
        assertTrue(output.contains("resolves to another version.") || output.contains("resolve to other versions."),
                "the message says the artifacts resolve to different versions: " + output);
        assertTrue(output.contains("gradle dependencyInsight --configuration " + configuration + " --dependency " + artifact),
                "the message gives the command that finds the declaration: " + output);
    }

    private static final String GROOVY_SETTINGS = """
            pluginManagement {
                repositories {
                    maven { url = providers.gradleProperty('graphqlToolsRepository').get() }
                    gradlePluginPortal()
                    mavenCentral()
                }
                plugins {
                    id 'io.micronaut.graphql.tools' version providers.gradleProperty('graphqlToolsVersion').get()
                }
            }

            def extraRepository = providers.gradleProperty('extraRepository').orNull

            dependencyResolutionManagement {
                repositories {
                    maven { url = providers.gradleProperty('graphqlToolsRepository').get() }
                    if (extraRepository) {
                        maven { url = extraRepository }
                    }
                    mavenCentral()
                }
            }

            rootProject.name = 'gradle-plugin-client'
            """;

    private static final String GROOVY_BUILD = """
            plugins {
                id 'java'
                id 'io.micronaut.graphql.tools'
            }

            java {
                sourceCompatibility = JavaVersion.toVersion('21')
                targetCompatibility = JavaVersion.toVersion('21')
            }

            dependencies {
                implementation platform("io.micronaut.platform:micronaut-platform:${micronautPlatformVersion}")
                implementation platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:${graphqlToolsVersion}")
                annotationProcessor platform("io.micronaut.platform:micronaut-platform:${micronautPlatformVersion}")
                annotationProcessor platform("io.micronaut.graphql.tools:micronaut-graphql-tools-bom:${graphqlToolsVersion}")
                implementation 'io.micronaut.graphql.tools:micronaut-graphql-tools'
                annotationProcessor 'io.micronaut.graphql.tools:micronaut-graphql-tools-processor%s'
                annotationProcessor 'io.micronaut:micronaut-inject-java'
                annotationProcessor 'io.micronaut.serde:micronaut-serde-processor'
                implementation 'io.micronaut.serde:micronaut-serde-jackson'
            %s
            }

            graphqlTools {
                codegen {
                    mode = 'CLIENT'
                    packageName = 'example.catalog'
                    schemaDirs.setFrom('src/main/graphql/catalog')
                }
                codegen('legacy') {
                    mode = 'CLIENT'
                    client { style = io.micronaut.graphql.tools.gradle.options.client.ClientStyle.APOLLO_LEGACY }
                    packageName = 'example.legacy'
                    schemaDirs.setFrom('src/main/graphql/catalog')
                }
            }

            // Prints the version of every GraphQL tools artifact that the build resolves, for the test to read.
            tasks.register('toolsVersions') {
                def resolved = ['graphqlToolsCodegenClasspath', 'compileClasspath', 'annotationProcessor']
                        .collect { project.configurations.getByName(it) }
                doLast {
                    resolved.each { configuration ->
                        configuration.incoming.resolutionResult.allComponents.collect { it.moduleVersion }
                                .findAll { it != null && it.group == 'io.micronaut.graphql.tools' }
                                .each { println "TOOLS ${configuration.name} ${it.name} ${it.version}" }
                    }
                }
            }
            """;

    static void publishEmptyArtifact(Path repository, String artifact, String version) {
        Path directory = repository.resolve(GROUP_PATH).resolve(artifact).resolve(version);
        try {
            java.nio.file.Files.createDirectories(directory);
            java.nio.file.Files.writeString(directory.resolve(artifact + "-" + version + ".pom"), """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <project xmlns="http://maven.apache.org/POM/4.0.0">
                      <modelVersion>4.0.0</modelVersion>
                      <groupId>io.micronaut.graphql.tools</groupId>
                      <artifactId>%s</artifactId>
                      <version>%s</version>
                    </project>
                    """.formatted(artifact, version));
            try (OutputStream out = java.nio.file.Files.newOutputStream(directory.resolve(artifact + "-" + version + ".jar"));
                 JarOutputStream jar = new JarOutputStream(out)) {
                jar.putNextEntry(new JarEntry("META-INF/empty"));
                jar.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
