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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The samples of the Gradle plugin pages of the guide: the assignment forms of the two DSLs, the spec container and the version
 * catalog, and the Groovy DSL variants of the client snippets, each built as written.
 */
class GradleDslSamplesTest {

    private static final String DSL = "gradle-dsl";
    private static final String CATALOG = "gradle-catalog";

    @Test
    void everyAssignmentFormOfTheGuideBuildsInBothDsls() {
        GradleSample sample = dslSample("assignment");

        BuildResult built = sample.build("build", "copyAppendsSources", "printAppendsOutput");

        for (String module : List.of("kotlin", "groovy")) {
            String path = ":" + module + ":";
            assertTrue(GradleSample.outcome(built, path + "generateGraphQL") != null, "the spec main has the task generateGraphQL");
            assertTrue(GradleSample.outcome(built, path + "generateAppendsGraphQL") != null, "the spec appends has the task generateAppendsGraphQL");
            assertTrue(GradleSample.outcome(built, path + "generateRegisteredGraphQL") != null, "the registered spec has the task generateRegisteredGraphQL");
            assertCompiled(sample, module, "example/catalog/model/Books");
            assertCompiled(sample, module, "example/appends/model/Books");
            assertCompiled(sample, module, "example/registered/model/Books");
            assertMapped(sample, module, "main", "example/catalog/model/BooksBooks.java", false);
            assertMapped(sample, module, "appends", "example/appends/model/BooksBooks.java", true);
            assertTrue(java.nio.file.Files.exists(sample.file(module + "/build/copied/appends/example/appends/model/Books.java")),
                    module + ": the copy task read the output directory of the spec");
        }
        assertTrue(built.getOutput().contains("OUTPUT appends"), "the spec reports the output directory of its task:\n" + built.getOutput());
        Report.record("gradle-dsl builds the assignment, append, register and wiring forms of the guide in the Kotlin and the Groovy DSL");
    }

    @Test
    void theFormsThatTheGuideCallsUnsupportedFailInTheKotlinDsl() {
        for (String line : List.of("includes += \"z\"", "typeMappings += mapOf(\"C\" to \"x.C\")", "typeMappings[\"C\"] = \"x.C\"")) {
            GradleSample sample = GradleSample.copyOf(DSL, "kotlin-unsupported-" + Math.abs(line.hashCode()));
            Files.write(sample.file("kotlin/build.gradle.kts"), Files.read(sample.file("kotlin/build.gradle.kts"))
                    + "\ngraphqlTools { codegen(\"extra\") { " + line + " } }\n");

            BuildResult failed = sample.buildAndFail(":kotlin:help");

            assertTrue(failed.getOutput().contains("Script compilation error"), line + " does not compile:\n" + failed.getOutput());
        }
    }

    @Test
    void theFormsThatTheGuideCallsUnsupportedFailInTheGroovyDsl() {
        for (String line : List.of("includes += 'z'", "includes << 'w'")) {
            GradleSample sample = dslSample("groovy-unsupported-" + Math.abs(line.hashCode()));
            Files.write(sample.file("groovy/build.gradle"), Files.read(sample.file("groovy/build.gradle"))
                    + "\ngraphqlTools { codegen('extra') { " + line + " } }\n");

            BuildResult failed = sample.buildAndFail(":groovy:help");

            assertTrue(failed.getOutput().contains("A problem occurred evaluating project ':groovy'"),
                    line + " fails the configuration:\n" + failed.getOutput());
        }
    }

    @Test
    void theVersionCatalogAppliesThePluginAndImportsTheBomInTheKotlinDsl() {
        GradleSample sample = GradleSample.copyOf(CATALOG, "kotlin");
        useBuiltVersion(sample);

        sample.build("compileJava");

        assertCompiled(sample, ".", "example/catalog/model/Books");
        Report.record("gradle-catalog resolves the plugin and the BOM from one version of libs.versions.toml in the Kotlin DSL");
    }

    @Test
    void theVersionCatalogAppliesThePluginAndImportsTheBomInTheGroovyDsl() {
        GradleSample sample = GradleSample.copyOf(CATALOG, "groovy");
        useBuiltVersion(sample);
        overlay(sample, "modes/groovy-dsl");

        sample.build("compileJava");

        assertCompiled(sample, ".", "example/catalog/model/Books");
        Report.record("gradle-catalog resolves the plugin and the BOM from one version of libs.versions.toml in the Groovy DSL");
    }

    @Test
    void theClientSnippetsBuildInTheGroovyDsl() {
        GradleSample sample = GradleSample.copyOf("gradle-plugin-client", "groovy-dsl");
        overlay(sample, "modes/groovy-dsl");

        sample.build("compileJava");

        assertCompiled(sample, ".", "example/catalog/model/Books");
        assertCompiled(sample, ".", "example/legacy/model/BooksQuery");
        assertTrue(java.nio.file.Files.exists(sample.file("build/generated/sources/graphqlTools/blocks")), "the client block of the guide generated");
        Report.record("gradle-plugin-client builds the client, style and client block snippets in the Groovy DSL");
    }

    @Test
    void theClientLayoutsBuildInTheGroovyDsl() {
        GradleSample sample = GradleSample.copyOf("client-layouts", "groovy-dsl");
        overlay(sample, "groovy-dsl");

        sample.build("build");

        assertCompiled(sample, "client-a", "example/a/model/Books");
        assertCompiled(sample, "client-b", "example/b/model/Books");
        assertCompiled(sample, "units", "example/catalog/model/CatalogBooks");
        assertCompiled(sample, "units", "example/inventory/model/Stock");
        assertCompiled(sample, "units", "example/reports/model/Reports");
        assertCompiled(sample, "styles", "example/legacy/model/BooksQuery");
        assertCompiled(sample, "styles", "example/records/model/Books");
        assertCompiled(sample, "scalars", "example/books/model/Total");
        assertCompiled(sample, "packages", "example/flat/FindBookQuery");
        assertCompiled(sample, "packages", "example/split/query/FindBookQuery");
        assertCompiled(sample, "packages", "example/split/type/BookInput");
        Report.record("client-layouts builds the canonical, the several-unit, the style, the package and the scalar layouts in the Groovy DSL");
    }

    private static GradleSample dslSample(String name) {
        GradleSample sample = GradleSample.copyOf(DSL, name);
        Path script = sample.file("groovy/build.gradle.groovy");
        Files.write(sample.file("groovy/build.gradle"), Files.read(script));
        try {
            java.nio.file.Files.delete(script);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sample;
    }

    private static void useBuiltVersion(GradleSample sample) {
        Files.replace(sample.file("gradle/libs.versions.toml"), "graphql-tools = \"1.0.0-M10\"",
                "graphql-tools = \"" + Environment.GRAPHQL_TOOLS_VERSION + "\"");
    }

    /** Replaces every Kotlin DSL script of the copy with the Groovy DSL script of the overlay directory at the same place. */
    private static void overlay(GradleSample sample, String overlayDirectory) {
        Path root = sample.dir();
        Path overlay = sample.file(overlayDirectory);
        try (Stream<Path> files = java.nio.file.Files.walk(root)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".gradle.kts")).toList()) {
                java.nio.file.Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try (Stream<Path> files = java.nio.file.Files.walk(overlay)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".gradle.groovy")).toList()) {
                String name = file.getFileName().toString();
                Path target = root.resolve(overlay.relativize(file)).resolveSibling(name.substring(0, name.length() - ".groovy".length()));
                Files.write(target, Files.read(file));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void assertCompiled(GradleSample sample, String module, String type) {
        assertTrue(java.nio.file.Files.exists(sample.file(module + "/build/classes/java/" + "main/" + type + ".class")),
                module + " compiled the generated " + type);
    }

    private static void assertMapped(GradleSample sample, String module, String spec, String source, boolean appended) {
        String text = Files.read(sample.file(module + "/build/generated/sources/graphqlTools/" + spec + "/" + source));
        assertTrue(text.contains("BigDecimal price"), module + " " + spec + ": the type mapping gives the price a BigDecimal:\n" + text);
        assertTrue(!appended || (text.contains("BigDecimal discount") && text.contains("BigDecimal tax")),
                module + " " + spec + ": putAll and the index assignment mapped the other fields:\n" + text);
    }
}
