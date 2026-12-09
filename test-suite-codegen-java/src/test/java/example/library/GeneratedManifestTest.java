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

import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import io.micronaut.graphql.tools.manifest.BindingManifest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The startup binding manifest of the generated contracts and models is the
// golden file. -Pmanifest.update rewrites it.
class GeneratedManifestTest {

    private static final String GOLDEN = "manifest/binding-manifest.txt";
    private static final String GENERATED_CANDIDATES =
            "META-INF/micronaut-graphql-tools/binding-index/example/generated/resolver/binding-index.expected";

    @Test
    void theStartupManifestOfTheGeneratedBindingMatchesTheGoldenFile() throws IOException {
        List<String> lines;
        try (ApplicationContext context = ApplicationContext.run()) {
            lines = context.getBean(BindingManifest.class).getLines();
        }
        assertFalse(lines.stream().anyMatch(line -> line.startsWith("!")), "a finding in the manifest: " + lines);
        String actual = String.join("\n", lines) + "\n";
        String update = System.getProperty("manifest.update");
        if (update != null) {
            Files.writeString(Path.of(update).resolve("binding-manifest.txt"), actual);
            return;
        }
        try (InputStream in = GeneratedManifestTest.class.getClassLoader().getResourceAsStream(GOLDEN)) {
            assertTrue(in != null, "missing " + GOLDEN);
            assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8), actual);
        }
    }

    @Test
    void theExpectedCandidatesMatchRuntimeAndSelectedBindingsMatchStartup() throws IOException {
        try (ApplicationContext context = ApplicationContext.run()) {
            BindingManifest manifest = context.getBean(BindingManifest.class);
            List<String> actual = manifest.getGeneratedBindingsProjection();
            try (InputStream in = GeneratedManifestTest.class.getClassLoader()
                    .getResourceAsStream(GENERATED_CANDIDATES)) {
                assertTrue(in != null, "missing " + GENERATED_CANDIDATES);
                List<String> expected = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
                assertEquals(expected, actual);
            }

            List<String> selected = manifest.getSelectedGeneratedBindingsProjection();
            assertFalse(selected.isEmpty());
            assertTrue(actual.containsAll(selected), () -> "selected bindings absent from generated candidates: " + selected);
            String book = selected(selected, "Query.book", "root");
            assertTrue(book.contains(" ; ARGUMENT:id ; "), book);
            String summary = selected(selected, "Book.summary", "resolver");
            assertTrue(summary.contains(" ; SOURCE ; "), summary);
            String reviews = selected(selected, "Book.reviews", "resolver");
            assertTrue(reviews.contains(" ; SOURCE,ARGUMENT:first ; "), reviews);
            selected(selected, "Book.title", "property");
            String bookInput = selected(selected, "BookInput", "input");
            assertTrue(bookInput.contains(" ; title,subtitle,genre,authorId,year ; "), bookInput);
            String genre = selected(selected, "Genre", "enum");
            assertTrue(genre.contains(" ; FICTION=FICTION,HISTORY=HISTORY,SCIENCE=SCIENCE ; "), genre);
            // the generated Node also permits the open interface Labelled, which no runtime object type names: the
            // runtime members differ from the generated ones, so Node stays a candidate and binds by the runtime rules
            assertTrue(actual.stream().anyMatch(it -> it.startsWith("Node -> interface ; ")), "Node candidate");
            assertTrue(selected.stream().noneMatch(it -> it.startsWith("Node -> ")), () -> "Node must not be selected: " + selected);
            String labelled = selected(selected, "Labelled", "interface");
            assertTrue(labelled.contains(" ; Tag=example.generated.model.Tag ; "), labelled);
            String searchResult = selected(selected, "SearchResult", "union");
            assertTrue(searchResult.contains(" ; Author=example.generated.model.Author,Book=example.generated.model.Book ; "),
                    searchResult);
            String citation = selected(selected, "Citation", "union");
            assertTrue(citation.contains(" ; Book=example.generated.model.Book,Review=example.generated.model.Review ; "), citation);
            String instant = selected(selected, "Instant", "scalar-assumption");
            assertTrue(instant.contains(" ; java.time.Instant ; runtime-authoritative ; "), instant);

            List<String> bindings = manifest.getLines();
            for (String candidate : selected) {
                if (candidate.startsWith("#")) {
                    continue;
                }
                String[] identity = candidate.split(" -> ", 2);
                String coordinate = identity[0];
                String kind = identity[1].split(" ; ", 2)[0];
                if (!kind.equals("root") && !kind.equals("resolver")) {
                    continue;
                }
                assertTrue(bindings.stream().anyMatch(line -> line.startsWith(coordinate)
                                && line.contains(" -> " + kind + " ; ")),
                        () -> "expected startup binding for generated candidate " + candidate + " in " + bindings);
            }

            assertTrue(bindings.stream().anyMatch(line -> line.startsWith("Book.title:")
                    && line.contains(" -> property ; example.generated.model.Book#title ; ")));
            assertTrue(bindings.stream().anyMatch(line -> line.startsWith("BookInput -> input ; example.generated.model.BookInput ; ")));
            assertTrue(bindings.stream().anyMatch(line -> line.startsWith("Genre -> enum ; example.generated.model.Genre ; ")));
            assertTrue(bindings.stream().anyMatch(line -> line.startsWith(
                    "SearchResult/Book -> resolves ; example.generated.model.Book ; ")));
            assertTrue(bindings.stream().anyMatch(line -> line.startsWith("Instant -> scalar ; Instant ; ")));

            GraphQLScalarMapping instantMapping = context.getBeansOfType(GraphQLScalarMapping.class).stream()
                    .filter(mapping -> mapping.getName().equals("Instant")).findFirst().orElseThrow();
            assertTrue(instantMapping.isInputClass(java.time.Instant.class));
            assertTrue(instantMapping.isOutputClass(java.time.Instant.class));
        }
    }

    private static String selected(List<String> projection, String subject, String kind) {
        String line = projection.stream().filter(it -> it.startsWith(subject + " -> " + kind + " ; "))
                .findFirst().orElse(null);
        assertNotNull(line, () -> "expected selected generated binding " + subject + " -> " + kind + " in " + projection);
        return line;
    }
}
