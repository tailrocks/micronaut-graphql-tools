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

import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaHashTest {

    private static final List<String> FILES = List.of(
            "type Query { book: Book }",
            "type Book { id: ID! }",
            "extend type Book { title: String }",
            "extend type Book { pages: Int }",
            "interface Node { id: ID! }",
            "extend interface Node { tag: String }",
            "extend interface Node { label: String }",
            "enum Genre { NOVEL }",
            "extend enum Genre { POETRY }",
            "extend enum Genre { DRAMA }",
            "input Filter { a: Int }",
            "extend input Filter { b: Int }",
            "extend input Filter { c: Int }",
            "union Hit = Book",
            "extend union Hit = Query",
            "scalar Date",
            "extend scalar Date @specifiedBy(url: \"https://example.org\")",
            "directive @tag on FIELD_DEFINITION",
            "schema { query: Query }",
            "extend schema @tag");

    private static String hash(List<String> files) {
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry();
        for (String file : files) {
            registry.merge(new SchemaParser().parse(file));
        }
        return SchemaHash.sha256(registry, providedDirective -> false);
    }

    @Test
    void theHashIs64HexDigits() {
        assertTrue(hash(FILES).matches("[0-9a-f]{64}"));
    }

    @Test
    void theFilesInAnyOrderWithTheirExtensionsInAnyOrderGiveOneHash() {
        String expected = hash(FILES);

        IntStream.rangeClosed(1, 40).forEach(seed -> {
            List<String> shuffled = new ArrayList<>(FILES);
            Collections.shuffle(shuffled, new Random(seed));
            assertEquals(expected, hash(shuffled), "seed " + seed);
        });
        List<String> reversed = new ArrayList<>(FILES);
        Collections.reverse(reversed);
        assertEquals(expected, hash(reversed));
    }

    @Test
    void theDefinitionsOfOneFileInAnyOrderGiveTheHashOfTheSameDefinitionsInSeparateFiles() {
        List<String> reversed = new ArrayList<>(FILES);
        Collections.reverse(reversed);

        assertEquals(hash(FILES), hash(List.of(String.join("\n", FILES))));
        assertEquals(hash(FILES), hash(List.of(String.join("\n", reversed))));
    }

    @Test
    void extensionsOfOneTypeInOneFileInAnyOrderGiveOneHash() {
        assertEquals(
                hash(List.of("type A { a: Int }", "extend type A { b: Int }", "extend type A { c: Int }")),
                hash(List.of("type A { a: Int }", "extend type A { c: Int }", "extend type A { b: Int }")));
    }

    @Test
    void commentsAndWhiteSpaceDoNotChangeTheHash() {
        assertEquals(hash(List.of("type A { a: Int }")),
                hash(List.of("# a comment\ntype   A   {\n\n  a : Int # trailing\n}")));
    }

    @Test
    void aChangeOfTheSchemaChangesTheHash() {
        List<String> withoutDrama = FILES.stream()
                .filter(file -> !file.equals("extend enum Genre { DRAMA }"))
                .toList();
        List<String> nullableId = FILES.stream()
                .map(file -> file.equals("type Book { id: ID! }") ? "type Book { id: ID }" : file)
                .toList();

        assertNotEquals(hash(FILES), hash(withoutDrama));
        assertNotEquals(hash(FILES), hash(nullableId));
    }

    @Test
    void theOrderOfTheFieldsInsideOneDefinitionIsPartOfTheHash() {
        assertNotEquals(hash(List.of("type A { a: Int b: Int }")), hash(List.of("type A { b: Int a: Int }")));
    }
}
