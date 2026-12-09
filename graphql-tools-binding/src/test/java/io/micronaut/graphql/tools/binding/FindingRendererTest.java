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

import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.finding.FindingRenderer;
import io.micronaut.graphql.tools.binding.internal.finding.SchemaLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FindingRendererTest {

    @Test
    void aFindingWithEveryPartRendersFourLines() {
        Finding finding = new Finding("argument-mismatch", "Query.books",
                "parameter `limit` binds no argument of Query.books (arguments: genre)",
                "example.BookQuery#books(example.GenreEnum,int)", null,
                new SchemaLocation("/work/app/schema.graphqls", 3, 3),
                "rename the parameter to an argument name");

        assertEquals("[argument-mismatch] Query.books: parameter `limit` binds no argument of Query.books (arguments: genre)."
                + "\n  at example.BookQuery#books(example.GenreEnum,int)"
                + "\n  schema /work/app/schema.graphqls:3:3"
                + "\n  fix: rename the parameter to an argument name", FindingRenderer.render(finding));
    }

    @Test
    void anInheritedMemberNamesTheContractThatDeclaresIt() {
        assertEquals("[unbound-resolver-method] Book.title: binds nothing.\n  at a.B#m() (declared in a.Contract)",
                FindingRenderer.render(new Finding("unbound-resolver-method", "Book.title", "binds nothing.",
                        "a.B#m()", "a.Contract", null, null)));
    }

    @Test
    void aFindingWithoutACoordinatePrintsADashAndASentenceEndsWithOnePeriod() {
        assertEquals("[schema-invalid] -: the schema has a duplicate type.",
                FindingRenderer.render(Finding.of("schema-invalid", null, "the schema has a duplicate type. ")));
    }

    @Test
    void theSameFindingRendersTheSameTextWhichIsWhatCompileTimeAndStartupRelyOn() {
        Finding first = Finding.of("unbound-enum-constant", "Genre", "constant POETRY has no value");
        Finding second = Finding.of("unbound-enum-constant", "Genre", "constant POETRY has no value");

        assertEquals(FindingRenderer.render(first), FindingRenderer.render(second));
    }
}
