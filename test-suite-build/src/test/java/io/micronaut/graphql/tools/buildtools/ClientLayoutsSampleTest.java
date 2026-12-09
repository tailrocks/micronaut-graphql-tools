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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The layouts of the client generation that the guide shows with Gradle, built as written: one canonical schema and set of operations
 * for several modules, several generation units in one module, two styles of one client, the flat and the split package layout of one legacy client, and a custom scalar that the build maps.
 */
class ClientLayoutsSampleTest {

    private static final String SAMPLE = "client-layouts";

    @Test
    void everyLayoutOfTheGuideGeneratesAndCompiles() {
        GradleSample sample = GradleSample.copyOf(SAMPLE, "layouts");

        BuildResult built = sample.build("build");

        assertCompiled(sample, "client-a", "example/a/model/Books");
        assertCompiled(sample, "client-b", "example/b/model/Books");
        assertCompiled(sample, "units", "example/catalog/model/CatalogBooks");
        assertCompiled(sample, "units", "example/inventory/model/Stock");
        assertCompiled(sample, "units", "example/reports/model/Reports");
        assertCompiled(sample, "styles", "example/legacy/model/BooksQuery");
        assertCompiled(sample, "styles", "example/records/model/Books");
        assertCompiled(sample, "scalars", "example/books/model/Total");
        assertCompiled(sample, "probe", "example/caller/ProbeCaller");
        assertCompiled(sample, "packages", "example/flat/FindBookQuery");
        assertCompiled(sample, "packages", "example/flat/BookInput");
        assertCompiled(sample, "packages", "example/flat/BookParts");
        assertCompiled(sample, "packages", "example/split/query/FindBookQuery");
        assertCompiled(sample, "packages", "example/split/mutation/CreateBookMutation");
        assertCompiled(sample, "packages", "example/split/VersionQuery");
        assertCompiled(sample, "packages", "example/split/type/BookInput");
        assertCompiled(sample, "packages", "example/split/type/Genre");
        assertCompiled(sample, "packages", "example/split/fragment/BookParts");
        assertTrue(java.nio.file.Files.exists(sample.file("units/build/generated/sources/graphqlTools/catalog/example/catalog/model/CatalogBooks.java")),
                "each unit has its own output directory:\n" + built.getOutput());
        Report.record("client-layouts builds the canonical, the several-unit, the style and the scalar layouts of the guide");
    }

    private static void assertCompiled(GradleSample sample, String module, String type) {
        assertTrue(java.nio.file.Files.exists(sample.file(module + "/build/classes/java/main/" + type + ".class")),
                module + " compiled the generated " + type);
    }
}
