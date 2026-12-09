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
package io.micronaut.graphql.tools.binding;

import io.micronaut.graphql.tools.binding.internal.manifest.ManifestRenderer;
import io.micronaut.graphql.tools.binding.internal.plan.BindingPlan;
import io.micronaut.graphql.tools.binding.internal.plan.BindingPlan.Entry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ManifestRendererTest {

    static Stream<Arguments> separatorParts() {
        return Stream.of(
                Arguments.of("a ; b", (Executable) () -> ManifestRenderer.diagnostic("unreachable", "a ; b")),
                Arguments.of("a -> b", (Executable) () -> ManifestRenderer.ignored("a -> b")),
                Arguments.of("a ; b", (Executable) () -> ManifestRenderer.render(
                        new BindingPlan(List.of(Entry.of("T", "object", () -> "a ; b")), List.of(), List.of()), List.of())));
    }

    static Stream<Arguments> asciiParts() {
        return Stream.of(
                Arguments.of("a.B#plain", "a.B#plain"),
                Arguments.of("a.É#x", "a.\\u00c9#x"),
                Arguments.of("a\nb", "a\\u000ab"),
                Arguments.of("a\\b", "a\\u005cb"),
                Arguments.of("a€b", "a\\u20acb"));
    }

    @Test
    void aPlanRendersAsTheHeaderAndTheSortedLines() {
        BindingPlan plan = new BindingPlan(List.of(
                new Entry("Query.book(id: ID!): Book", "root", () -> "a.R#book(java.lang.String)", () -> "a.Book",
                        () -> "a.Book"),
                Entry.of("Book", "object", () -> "a.Book"),
                Entry.of("Genre.FICTION", "enumValue", () -> "a.Genre#FICTION")),
                List.of(ManifestRenderer.diagnostic("unreachable", "Orphan")),
                List.of(ManifestRenderer.ignored("a.R#hidden()")));

        ManifestRenderer.Rendered rendered = ManifestRenderer.render(plan, List.of("# binder: test"));

        assertEquals(List.of("# graphql-binding-manifest 2", "# binder: test"), rendered.header());
        assertEquals(List.of(
                "!unreachable Orphan",
                "Book -> object ; a.Book ; - ; -",
                "Genre.FICTION -> enumValue ; a.Genre#FICTION ; - ; -",
                "Query.book(id: ID!): Book -> root ; a.R#book(java.lang.String) ; a.Book ; a.Book",
                "~ignored a.R#hidden()"), rendered.lines());
    }

    @Test
    void theTextsOfAnEntryAreReadWhenThePlanIsRenderedNotBefore() {
        AtomicInteger reads = new AtomicInteger();
        BindingPlan plan = new BindingPlan(List.of(new Entry("T", "object",
                () -> {
                    reads.incrementAndGet();
                    return "a.T";
                },
                () -> {
                    reads.incrementAndGet();
                    return "-";
                },
                () -> {
                    reads.incrementAndGet();
                    return "-";
                })), List.of(), List.of());

        assertEquals(0, reads.get());

        ManifestRenderer.render(plan, List.of());

        assertEquals(3, reads.get());
    }

    @ParameterizedTest
    @MethodSource("separatorParts")
    void aPartThatHoldsASeparatorCannotBeWritten(String part, Executable action) {
        IllegalStateException e = assertThrows(IllegalStateException.class, action);

        assertEquals("Cannot write the binding manifest: \"" + part + "\" contains a separator (\"->\" or \";\").",
                e.getMessage());
    }

    @ParameterizedTest
    @MethodSource("asciiParts")
    void theTextIsAsciiAndEscapesCharactersOutsidePrintableAscii(
            String part, String escaped) {
        assertEquals("~ignored " + escaped, ManifestRenderer.ignored(part));
    }

    @Test
    void theHeaderHasTheThreeLinesAfterTheFormatLineInThisOrder() {
        assertEquals(List.of("# binder: micronaut-graphql-tools 1.0.0", "# graphql-java: unknown", "# schema-sha256: ab"),
                ManifestRenderer.header("1.0.0", "unknown", "ab"));
        assertEquals("# graphql-binding-manifest " + ManifestRenderer.VERSION, ManifestRenderer.FORMAT);
    }

    @Test
    void aPlanDoesNotChangeWhenTheListsItWasBuiltFromDo() {
        List<Entry> entries = new ArrayList<>(List.of(Entry.of("T", "object", () -> "a.T")));
        BindingPlan plan = new BindingPlan(entries, List.of(), List.of());

        entries.clear();

        assertEquals(1, plan.entries().size());
    }
}
