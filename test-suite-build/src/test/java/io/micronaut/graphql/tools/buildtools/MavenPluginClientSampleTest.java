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
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client mode of the Maven plugin with the real {@code mvn}: two executions, one for each client, each with its own schema,
 * package and output directory; a directory of operations beside the project; the include and exclude rules; one diagnostic for two
 * operations of one name; the same output for any order of files and directories; and the skipped run of an execution whose inputs did
 * not change, while the other one runs again.
 */
class MavenPluginClientSampleTest {

    private static final String SAMPLE = "maven-plugin-client";
    private static final String CATALOG = "target/generated-sources/catalog/";
    private static final String INVENTORY = "target/generated-sources/inventory/";
    private static final String CATALOG_MODEL = CATALOG + "java/example/catalog/model/";
    private static final String INVENTORY_MODEL = INVENTORY + "java/example/inventory/model/";
    private static final String MAPPINGS = "META-INF/micronaut-graphql-tools/type-mappings.properties";
    private static final String SHARED = "../shared-operations/";
    private static final String GENERATED_NOTE = "Generated GraphQL sources in";
    private static final String UP_TO_DATE = "The generated GraphQL sources in";

    private static final String AUTHOR_WITH_BOOKS = "query AuthorWithBooks($id: ID!) { author(id: $id) { name books { title } } }\n";

    /** The sample, and the directory of operations beside it that its pom names. */
    private static MavenSample copyOf(String scenario) {
        MavenSample sample = MavenSample.copyOf(SAMPLE, scenario);
        Files.deleteTree(sample.file(SHARED));
        Files.write(sample.file(SHARED + "AuthorWithBooks.graphql"), AUTHOR_WITH_BOOKS);
        return sample;
    }

    private static boolean exists(MavenSample sample, String path) {
        return java.nio.file.Files.exists(sample.file(path));
    }

    private static Map<String, String> snapshot(MavenSample sample, String directory) {
        Path root = sample.file(directory);
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> paths = java.nio.file.Files.walk(root)) {
            for (Path file : paths.filter(java.nio.file.Files::isRegularFile).toList()) {
                if (!file.getFileName().toString().startsWith(".")) {
                    files.put(root.relativize(file).toString(), Files.read(file));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }

    @Test
    void eachExecutionGeneratesItsOwnPackageFromItsOwnSchemaAndTheProjectCompilesBoth() {
        MavenSample sample = copyOf("two-clients");

        MavenSample.Result built = sample.run("compile");

        assertEquals(0, built.exitCode(), built.output());
        for (String type : new String[] {"GetBook", "GetBookVariables", "ListBooks", "AuthorWithBooks", "Genre"}) {
            assertTrue(exists(sample, CATALOG_MODEL + type + ".java"), type + " of the catalog:\n" + built.output());
            assertTrue(exists(sample, "target/classes/example/catalog/model/" + type + ".class"), type + " was compiled:\n" + built.output());
        }
        for (String type : new String[] {"StockOf", "StockOfVariables", "Unit"}) {
            assertTrue(exists(sample, INVENTORY_MODEL + type + ".java"), type + " of the inventory:\n" + built.output());
            assertTrue(exists(sample, "target/classes/example/inventory/model/" + type + ".class"), type + " was compiled:\n" + built.output());
        }
        assertFalse(exists(sample, CATALOG_MODEL + "StockOf.java"));
        assertFalse(exists(sample, INVENTORY_MODEL + "GetBook.java"));
        assertTrue(exists(sample, CATALOG + ".graphql-tools-generated") && exists(sample, INVENTORY + ".graphql-tools-generated"),
                "each execution has a manifest of its own");
        assertTrue(exists(sample, "target/classes/example/Main.class"), built.output());
    }

    @Test
    void anExecutionWithTheLegacyClientStyleGeneratesThatStyleIntoItsOwnPackage() {
        MavenSample sample = copyOf("legacy-style");
        MavenSample.Result built = sample.run("compile");

        assertEquals(0, built.exitCode(), built.output());
        assertTrue(exists(sample, "target/classes/example/legacy/model/StockOfQuery.class"), "the request class of the legacy style:\n" + built.output());
        assertTrue(exists(sample, "target/classes/example/legacy/model/StockOfQuery$Data.class"), "its nested data record:\n" + built.output());
        assertTrue(exists(sample, "target/classes/example/inventory/model/StockOf.class"), "the default style of the other execution:\n" + built.output());
        assertFalse(exists(sample, "target/classes/example/legacy/model/StockOf.class"));
        assertTrue(exists(sample, "target/classes/example/legacy/model/type/Unit.class"), "the enum is in the type package of the split layout:\n" + built.output());
        assertFalse(exists(sample, "target/classes/example/legacy/model/Unit.class"));
    }

    @Test
    void onlyOneExecutionPublishesTheTypeMappingsFileOfTheModule() {
        MavenSample sample = copyOf("mappings");

        MavenSample.Result built = sample.run("compile");

        assertEquals(0, built.exitCode(), built.output());
        assertTrue(exists(sample, CATALOG + "resources/" + MAPPINGS), built.output());
        assertFalse(exists(sample, INVENTORY + "resources/" + MAPPINGS), "the inventory publishes no mappings:\n" + built.output());
        String published = Files.read(sample.file("target/classes/" + MAPPINGS));
        assertTrue(published.contains("Genre="), published);
        assertFalse(published.contains("Unit="), published);
    }

    @Test
    void aChangedDocumentBesideTheProjectRunsOnlyTheExecutionThatReadsIt() {
        MavenSample sample = copyOf("incremental");
        assertEquals(0, sample.run("compile").exitCode());
        Map<String, String> inventory = snapshot(sample, INVENTORY);

        MavenSample.Result unchanged = sample.run("compile");
        assertEquals(0, unchanged.exitCode(), unchanged.output());
        assertEquals(3, count(unchanged.output(), UP_TO_DATE), unchanged.output());
        assertFalse(unchanged.output().contains(GENERATED_NOTE), unchanged.output());

        Map<String, String> catalog = snapshot(sample, CATALOG);
        Files.write(sample.file(SHARED + "AuthorWithBooks.graphql"),
                "query AuthorWithBooks($id: ID!) { author(id: $id) { name books { title genre } } }\n");
        MavenSample.Result changed = sample.run("compile");

        assertEquals(0, changed.exitCode(), changed.output());
        assertEquals(1, count(changed.output(), GENERATED_NOTE), changed.output());
        assertEquals(2, count(changed.output(), UP_TO_DATE), changed.output());
        assertEquals(inventory, snapshot(sample, INVENTORY));
        Map<String, String> after = snapshot(sample, CATALOG);
        assertNotEquals(catalog, after);
        for (String path : after.keySet()) {
            if (!java.util.Objects.equals(catalog.get(path), after.get(path))) {
                assertTrue(path.contains("AuthorWithBooks"), "only the files of the changed operation differ: " + path);
            }
        }
    }

    @Test
    void theIncludeAndExcludeRulesSelectTheOperationDocuments() {
        MavenSample sample = copyOf("exclude");
        Files.write(sample.file("src/main/graphql/catalog/drafts/Broken.graphql"), "query Broken { nope }\n");

        MavenSample.Result excluded = sample.run("compile");

        assertEquals(0, excluded.exitCode(), excluded.output());
        assertFalse(exists(sample, CATALOG_MODEL + "Broken.java"));

        Files.replace(sample.file("pom.xml"), "<operationExclude>**/drafts/**</operationExclude>", "");
        MavenSample.Result included = sample.run("compile");

        assertNotEquals(0, included.exitCode(), included.output());
        assertTrue(included.output().contains("[operation-invalid]"), included.output());
        assertTrue(included.output().contains("nope"), included.output());
    }

    @Test
    void twoOperationsOfOneNameInTwoDirectoriesFailWithOneDiagnosticThatNamesBothFiles() {
        String[][] pairs = {
                {"identical", "query GetBook($id: ID!) { book(id: $id) { id title genre author { name } } }\n"},
                {"different selections", "query GetBook($id: ID!) { book(id: $id) { id } }\n"},
                {"different arguments", "query GetBook { books { id } }\n"}};
        for (String[] pair : pairs) {
            MavenSample sample = copyOf("duplicate-" + pair[0].replace(' ', '-'));
            Files.write(sample.file(SHARED + "GetBook.graphql"), pair[1]);

            MavenSample.Result failed = sample.run("compile");

            assertNotEquals(0, failed.exitCode(), pair[0] + ":\n" + failed.output());
            assertEquals(1, count(failed.output(), "[duplicate-operation]"), pair[0] + ":\n" + failed.output());
            assertTrue(failed.output().contains("src/main/graphql/catalog/GetBook.graphql:"), failed.output());
            assertTrue(failed.output().contains("../shared-operations/GetBook.graphql:"), failed.output());
            assertFalse(exists(sample, CATALOG + ".graphql-tools-generated"), "nothing is recorded for a failed run");
        }
    }

    @Test
    void aDeprecatedRequiredInputPassesTheCheckOfTheGeneratedInterfaceWhenTheProcessorAllowsItToo() {
        MavenSample sample = generatedInterfaceWithDeprecatedRequiredInput("deprecated-required-allowed",
                "\n            <arg>-Amicronaut.graphql.tools.processor.client.deprecated.required.inputs=allow</arg>");

        MavenSample.Result built = sample.run("compile");

        assertEquals(0, built.exitCode(), built.output());
        assertTrue(exists(sample, "target/classes/example/catalog/CatalogClient.class"), "the project compiled the generated interface:\n" + built.output());
        assertTrue(built.output().contains("the required input 'Filter.title'") && built.output().contains("is deprecated"),
                "the processor warns with the input:\n" + built.output());
    }

    @Test
    void aDeprecatedRequiredInputStillFailsTheCheckOfTheGeneratedInterfaceByDefault() {
        MavenSample sample = generatedInterfaceWithDeprecatedRequiredInput("deprecated-required-default", "");

        MavenSample.Result failed = sample.run("compile");

        assertNotEquals(0, failed.exitCode(), failed.output());
        assertTrue(exists(sample, CATALOG_MODEL + "GetBook.java"), "the generator allowed the input:\n" + failed.output());
        assertTrue(failed.output().contains("[client-schema-invalid]"), failed.output());
        assertTrue(failed.output().contains("Filter.title"), "the message names the input:\n" + failed.output());
    }

    /** The sample with a generated interface, a deprecated required input that the generator allows, and the processor of the compile-time checks. */
    private static MavenSample generatedInterfaceWithDeprecatedRequiredInput(String scenario, String processorArguments) {
        MavenSample sample = copyOf(scenario);
        // the operations of a generated interface are read from the client directory the processor gets, so none lies beside the project
        Files.deleteTree(sample.file(SHARED));
        Files.write(sample.file("src/main/graphql/catalog/AuthorWithBooks.graphql"), AUTHOR_WITH_BOOKS);
        Files.replace(sample.file("pom.xml"), "<operationDirectory>${project.basedir}/../shared-operations</operationDirectory>", "");
        Files.write(sample.file("src/main/graphql/catalog/schema.graphqls"), Files.read(sample.file("src/main/graphql/catalog/schema.graphqls"))
                .replace("  author(id: ID!): Author\n", "  author(id: ID!): Author\n  search(filter: Filter!): [Book!]!\n")
                + "\ninput Filter {\n  title: String! @deprecated(reason: \"use id\")\n  id: ID\n}\n");
        Files.replace(sample.file("pom.xml"), "<packageName>example.catalog</packageName>",
                "<packageName>example.catalog</packageName>\n              <generateInterface>true</generateInterface>\n"
                        + "              <clientInterface>CatalogClient</clientInterface>\n              <clientSchema>catalog</clientSchema>\n"
                        + "              <deprecatedRequiredInputs>ALLOW</deprecatedRequiredInputs>");
        Files.replace(sample.file("pom.xml"), "<clientStyle>APOLLO_LEGACY</clientStyle>",
                "<clientStyle>APOLLO_LEGACY</clientStyle>\n              <deprecatedRequiredInputs>ALLOW</deprecatedRequiredInputs>");
        Files.replace(sample.file("pom.xml"), "<plugins>", """
                <plugins>
                      <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-compiler-plugin</artifactId>
                        <configuration>
                          <annotationProcessorPaths combine.children="append">
                            <path>
                              <groupId>io.micronaut.graphql.tools</groupId>
                              <artifactId>micronaut-graphql-tools-processor</artifactId>
                              <version>${micronaut.graphql.tools.version}</version>
                            </path>
                          </annotationProcessorPaths>
                          <compilerArgs combine.children="append">
                            <arg>-Amicronaut.graphql.tools.processor.client.dirs=${project.basedir}/src/main/graphql</arg>"""
                + processorArguments + """

                          </compilerArgs>
                        </configuration>
                      </plugin>""");
        return sample;
    }

    @Test
    void duplicateOperationsDeduplicateLetsIdenticalDocumentsPassAndStillFailsOnADifferingOne() {
        MavenSample sample = copyOf("deduplicate");
        Files.write(sample.file(SHARED + "GetBook.graphql"), Files.read(sample.file("src/main/graphql/catalog/GetBook.graphql")));
        Files.replace(sample.file("pom.xml"), "<packageName>example.catalog</packageName>",
                "<packageName>example.catalog</packageName>\n              <duplicateOperations>DEDUPLICATE</duplicateOperations>");

        MavenSample.Result identical = sample.run("compile");

        assertEquals(0, identical.exitCode(), identical.output());
        assertTrue(exists(sample, CATALOG_MODEL + "GetBook.java"), identical.output());

        Files.write(sample.file(SHARED + "GetBook.graphql"), "query GetBook($id: ID!) { book(id: $id) { id } }\n");
        MavenSample.Result differing = sample.run("compile");

        assertNotEquals(0, differing.exitCode(), differing.output());
        assertEquals(1, count(differing.output(), "[duplicate-operation]"), differing.output());
        assertTrue(differing.output().contains("src/main/graphql/catalog/GetBook.graphql:"), differing.output());
        assertTrue(differing.output().contains("../shared-operations/GetBook.graphql:"), differing.output());
    }

    @Test
    void theOutputIsTheSameForAnyOrderOfFilesAndDirectories() {
        MavenSample sample = copyOf("order");
        assertEquals(0, sample.run("compile").exitCode());
        Map<String, String> expected = snapshot(sample, CATALOG);

        String pom = Files.read(sample.file("pom.xml"));
        Files.write(sample.file("pom.xml"), pom.replace(
                "<operationDirectory>${project.basedir}/src/main/graphql/catalog</operationDirectory>\n"
                        + "                <operationDirectory>${project.basedir}/../shared-operations</operationDirectory>",
                "<operationDirectory>${project.basedir}/../shared-operations</operationDirectory>\n"
                        + "                <operationDirectory>${project.basedir}/src/main/graphql/catalog</operationDirectory>"));
        Files.write(sample.file(SHARED + "Everything.graphql"), AUTHOR_WITH_BOOKS + Files.read(sample.file("src/main/graphql/catalog/ListBooks.graphql")));
        Files.deleteTree(sample.file(SHARED + "AuthorWithBooks.graphql"));
        Files.deleteTree(sample.file("src/main/graphql/catalog/ListBooks.graphql"));
        Files.write(sample.file("src/main/graphql/catalog/a/z.graphql"), Files.read(sample.file("src/main/graphql/catalog/GetBook.graphql")));
        Files.deleteTree(sample.file("src/main/graphql/catalog/GetBook.graphql"));

        MavenSample.Result rebuilt = sample.run("compile");

        assertEquals(0, rebuilt.exitCode(), rebuilt.output());
        assertTrue(rebuilt.output().contains(GENERATED_NOTE), "the catalog ran again:\n" + rebuilt.output());
        assertEquals(expected, snapshot(sample, CATALOG));
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) {
            count++;
        }
        return count;
    }
}
