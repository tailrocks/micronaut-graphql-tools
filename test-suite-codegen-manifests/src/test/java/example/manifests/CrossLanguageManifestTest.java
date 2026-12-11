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
package example.manifests;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The golden manifests of the generator suites, read as data. Each row is "coordinate -> kind ; implementation ; type ; type".
class CrossLanguageManifestTest {

    private static final Path ROOT = Path.of(System.getProperty("suites.root"));
    private static final List<String> SUITES = List.of(System.getProperty("suites.names").split(","));

    // Why the implementation class of a root or resolver row is dropped: the class that holds a resolver is a language choice (Java and
    // the bean style nest it in a holder class, Kotlin has top-level classes, Groovy static nested ones). The method and its parameter
    // types stay, and no other kind of row is touched.
    private static final Set<String> KINDS_WITH_LANGUAGE_CLASS = Set.of("root", "resolver");
    private static final Pattern IMPLEMENTATION = Pattern.compile("^(?:[\\w.]+[.$])?(?:\\w+)#(.+)$");

    private static final Pattern BINDING_TEST = Pattern.compile("^GeneratedBinding(?:Test|Spec)\\.(?:java|kt|groovy)$");

    private static final Pattern ROW = Pattern.compile("^(.+?) -> (\\w+) ; (.*)$");

    @Test
    void everySuiteBuildsFromTheOneSharedSchema() throws IOException {
        assertTrue(Files.isRegularFile(ROOT.resolve("config/codegen-suites/resources/graphql/schema.graphqls")));
        for (String suite : SUITES) {
            Path own = ROOT.resolve("test-suite-codegen-" + suite + "/src/main/resources/graphql");
            if (Files.isDirectory(own)) {
                try (Stream<Path> copies = Files.walk(own)) {
                    assertEquals(List.of(), copies.filter(p -> p.toString().endsWith(".graphqls")).toList(), suite + " keeps its own copy of the schema");
                }
            }
        }
    }

    @Test
    void theManifestsAreIdenticalAfterTheLanguageClassIsDropped() throws IOException {
        List<String> reference = normalised(SUITES.get(0));
        assertFalse(reference.isEmpty());
        for (String suite : SUITES.subList(1, SUITES.size())) {
            assertEquals(reference, normalised(suite), "the manifest of " + suite + " differs from the one of " + SUITES.get(0));
        }
    }

    @Test
    void onlyRootAndResolverRowsDifferBeforeNormalisation() throws IOException {
        List<String> reference = lines(SUITES.get(0));
        for (String suite : SUITES) {
            List<String> own = lines(suite);
            assertEquals(reference.size(), own.size(), suite);
            for (int i = 0; i < own.size(); i++) {
                if (!reference.get(i).equals(own.get(i))) {
                    String kind = row(own.get(i)).group(2);
                    assertTrue(KINDS_WITH_LANGUAGE_CLASS.contains(kind), suite + " differs in a " + kind + " row: " + own.get(i));
                }
            }
        }
    }

    @Test
    void everyManifestCoversEachArtifactKind() throws IOException {
        for (String suite : SUITES) {
            List<String> rows = lines(suite);
            Set<String> kinds = rows.stream().map(r -> row(r).group(2)).collect(Collectors.toSet());
            for (String kind : List.of("object", "interface", "union", "enum", "input", "inputField", "resolver", "root")) {
                assertTrue(kinds.contains(kind), suite + " has no " + kind + " row");
            }
            assertTrue(rows.stream().anyMatch(r -> r.startsWith("Subscription.") && r.contains(" -> root ; ")), suite + ": no subscription");
            assertTrue(rows.stream().anyMatch(r -> r.contains(" -> inputField ; ") && r.contains("ArgumentValue<")),
                    suite + ": no input field that tracks omission");
            assertFalse(rows.stream().anyMatch(r -> r.startsWith("!")), suite + ": a finding in the manifest");
        }
    }

    // A suite whose binding test stops querying a kind of artifact fails here, whichever language it is written in.
    @Test
    void everySuiteRunsAQueryForEachArtifactKind() throws IOException {
        List<String> probes = List.of("book(id:", "summary", "reviews(", "genre: SCIENCE", "patchBook", "subtitle: null", "subscription {",
                "addBook", "notes {", "entries {", "node(id:", "search(text:", "citations {", "shelf(id:", "started", "{ class }");
        for (String suite : SUITES) {
            Path tests = ROOT.resolve("test-suite-codegen-" + suite + "/src/test");
            String source;
            try (Stream<Path> files = Files.walk(tests)) {
                // Only the shared binding test: other tests of a suite may start with the same words (GeneratedBindingsBehaviorTest).
                List<Path> binding = files.filter(p -> BINDING_TEST.matcher(p.getFileName().toString()).matches()).toList();
                assertEquals(1, binding.size(), suite + ": the binding test");
                source = Files.readString(binding.get(0));
            }
            for (String probe : probes) {
                assertTrue(source.contains(probe), suite + ": its binding test has no query with `" + probe + "`");
            }
        }
    }

    private static List<String> lines(String suite) throws IOException {
        Path golden = ROOT.resolve("test-suite-codegen-" + suite + "/src/test/resources/manifest/binding-manifest.txt");
        List<String> lines = Files.readAllLines(golden);
        if (suite.equals("java-bean")) {
            // The bean suite renames the Java property of BookFilter.minYear on purpose (identifierMappings) to prove that a bean input binds
            // by its SDL name; that is the one row whose member name differs, so it is mapped back to the shared name here.
            lines = lines.stream().map(l -> l.startsWith("BookFilter.minYear: ") ? l.replace("BookFilter#fromYear", "BookFilter#minYear") : l).toList();
        }
        return lines;
    }

    private static List<String> normalised(String suite) throws IOException {
        List<String> out = new ArrayList<>();
        for (String line : lines(suite)) {
            Matcher row = row(line);
            String kind = row.group(2);
            if (!KINDS_WITH_LANGUAGE_CLASS.contains(kind)) {
                out.add(line);
                continue;
            }
            String[] cells = row.group(3).split(" ; ", -1);
            Matcher implementation = IMPLEMENTATION.matcher(cells[0]);
            assertTrue(implementation.matches(), suite + ": no implementation in " + line);
            cells[0] = "#" + implementation.group(1);
            cells[1] = cells[1].replace("kotlinx.coroutines.flow.Flow<", "org.reactivestreams.Publisher<");
            out.add(row.group(1) + " -> " + kind + " ; " + String.join(" ; ", cells));
        }
        return out;
    }

    private static Matcher row(String line) {
        Matcher m = ROW.matcher(line);
        assertTrue(m.matches(), "not a manifest row: " + line);
        return m;
    }
}
