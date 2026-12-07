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
package example.library;

import io.micronaut.graphql.tools.codegen.GenerationResult;
import io.micronaut.graphql.tools.codegen.GeneratedFile;
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.OptionsResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

// JVM only: it runs the generator, which is a build-time tool and not part of the application
@DisabledInNativeImage
class RegenerationTest {

    @TempDir
    Path directory;

    private Map<String, String> generate(String schema) throws IOException {
        Path dir = Files.createDirectories(directory.resolve(Integer.toString(schema.hashCode())));
        Files.writeString(dir.resolve("schema.graphqls"), schema);
        OptionsResult parsed = Options.fromMap(Map.ofEntries(
                Map.entry("packageName", "example.generated"),
                Map.entry("interfaceTypes.size", "1"), Map.entry("interfaceTypes.0", "@open"),
                Map.entry("inputOmission", "ARGUMENT_VALUE"),
                Map.entry("resolverFields.size", "1"), Map.entry("resolverFields.0", "Book.summary"),
                Map.entry("identifierMappings.Query.class", "classValue")));
        GenerationResult result = GraphQLCodeGenerator.builder().withSchemaDirectory(dir)
                .withOutputDirectory(directory.resolve("out")).withOptions(parsed.options()).build().generate();
        assertFalse(result.hasErrors(), result.diagnostics().toString());
        Map<String, String> files = new TreeMap<>();
        for (GeneratedFile file : result.files()) {
            files.put(file.path(), file.content());
        }
        return files;
    }

    private static String schema() throws IOException {
        try (InputStream in = RegenerationTest.class.getClassLoader().getResourceAsStream("graphql/schema.graphqls")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static TreeSet<String> changed(Map<String, String> before, Map<String, String> after) {
        TreeSet<String> changed = new TreeSet<>();
        for (String path : after.keySet()) {
            if (!after.get(path).equals(before.get(path))) {
                changed.add(path);
            }
        }
        for (String path : before.keySet()) {
            if (!after.containsKey(path)) {
                changed.add(path);
            }
        }
        return changed;
    }

    @Test
    void generatingTheSameSchemaTwiceWritesIdenticalFiles() throws IOException {
        assertEquals(generate(schema()), generate(schema()));
    }

    @Test
    void aNewFieldOfOneTypeChangesTheFilesOfThatTypeOnly() throws IOException {
        Map<String, String> before = generate(schema());
        Map<String, String> after = generate(schema().replace("  name: String!\n  born: Instant\n", "  name: String!\n  born: Instant\n  email: String\n"));
        assertEquals(new TreeSet<>(java.util.List.of(
                "example/generated/model/Author.java",
                "example/generated/names/AuthorNames.java")), changed(before, after));
    }

    @Test
    void aNewQueryFieldAddsItsContractAndTouchesTheNameConstantsOfTheRootOnly() throws IOException {
        Map<String, String> before = generate(schema());
        Map<String, String> after = generate(schema().replace("  started: Instant!\n", "  started: Instant!\n  count: Int!\n"));
        assertEquals(new TreeSet<>(java.util.List.of(
                "example/generated/resolver/CountQueryResolver.java",
                "example/generated/names/QueryNames.java")), changed(before, after));
    }
}
