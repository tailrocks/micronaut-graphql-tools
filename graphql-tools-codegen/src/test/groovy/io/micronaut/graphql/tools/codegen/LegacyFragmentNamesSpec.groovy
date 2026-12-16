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
package io.micronaut.graphql.tools.codegen

import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Fragment names that used to collide with the result types of the legacy client style (#1001): a fragment is a class of its own with
 * nested types, so a fragment named like another fragment followed by a response key, like a response key or like a schema type generates
 * and compiles in one package, and each variant has a golden snapshot.
 */
class LegacyFragmentNamesSpec extends Specification {

    @TempDir Path dir

    static final Path FIXTURE = Paths.get(LegacyFragmentNamesSpec.getResource('/schema/client-legacy-fragment-names').toURI())

    @Unroll
    def "a fragment named like #variant generates, compiles and matches the golden snapshot"() {
        given:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY).build())
                .withSchemaDirectory(FIXTURE).withOperationDirectory(FIXTURE.resolve("ops/$directory")).build().generate()

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR || it.severity() == Diagnostic.Severity.WARNING }.isEmpty()
        new GoldenFiles().assertMatches("client-legacy-fragment-names-$directory", result.files())
        ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragment-names'), result.files()).success

        where:
        variant                                                           | directory
        'the name of a fragment and a response key (Book and BookDetails)' | 'reproducer'
        'a response key (Details and Review)'                              | 'response-key'
        'the name of a fragment and a response key, as a fragment on a type' | 'concatenation'
        'a schema type (Author, BookDetails and Review)'                   | 'schema-type'
    }
}
