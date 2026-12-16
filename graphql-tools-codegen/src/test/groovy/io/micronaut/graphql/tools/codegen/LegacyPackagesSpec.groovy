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

import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The package layout of the legacy client style (#1002) against the legacy generator, the test oracle of #967: the package of every
 * top-level type of this generator, the request classes, the inputs, the enums and the fragments, is the package that the legacy generator
 * gives the type for the same documents, which lie in subdirectories. The oracle is on the class path when the build resolved it
 * ({@code codegen.legacy.classpath}), and the tests skip themselves when it is not; the golden snapshots of {@link ClientPackageLayoutSpec}
 * do not need it.
 */
@IgnoreIf({ !LegacyOracle.available() })
class LegacyPackagesSpec extends Specification {

    @TempDir Path dir

    static final Path FIXTURE = Paths.get(LegacyPackagesSpec.getResource('/schema/client-legacy-packages').toURI())
    static final Path OPERATIONS = FIXTURE.resolve('ops')

    @Shared List<Path> documents

    def setupSpec() {
        documents = Files.walk(OPERATIONS).withCloseable { it.filter { it.toString().endsWith('.graphql') }.sorted().toList() }
    }

    def "SPLIT with SOURCE gives every top-level type the package of the legacy generator"() {
        given:
        def root = Files.createTempDirectory(dir, 'legacy-packages')
        Files.copy(FIXTURE.resolve('schema.graphqls'), root.resolve('schema.graphqls'))
        def copies = documents.collect { document ->
            def target = root.resolve(OPERATIONS.relativize(document).toString())
            Files.createDirectories(target.parent)
            Files.copy(document, target)
        }
        def legacy = LegacyOracle.packages(root.resolve('schema.graphqls'), root, copies)

        expect:
        legacy.keySet() - 'CustomType' == ['BookFilter', 'BookInput', 'BookParts', 'CreateBookMutation', 'FindBookQuery', 'Genre', 'SearchBooksQuery',
                                           'VersionQuery'] as Set
        legacy.CreateBookMutation == 'com.example.mutation'
        legacy.BookParts == 'com.example.fragment'
        packages(ClientPackageLayout.SPLIT, OperationPackages.SOURCE) == legacy.findAll { it.key != 'CustomType' }
    }

    def "SPLIT gives the request classes the package of the root, as the legacy generator does for documents at the root"() {
        given:
        def root = Files.createTempDirectory(dir, 'legacy-packages')
        Files.copy(FIXTURE.resolve('schema.graphqls'), root.resolve('schema.graphqls'))
        def copies = documents.collect { document ->
            Files.copy(document, root.resolve(document.fileName.toString()))
        }
        def legacy = LegacyOracle.packages(root.resolve('schema.graphqls'), root, copies)

        expect:
        legacy.FindBookQuery == 'com.example'
        packages(ClientPackageLayout.SPLIT, OperationPackages.MODEL) == legacy.findAll { it.key != 'CustomType' }
    }

    private static Map<String, String> packages(ClientPackageLayout layout, OperationPackages operations) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').modelPackage('com.example')
                        .clientStyle(ClientStyle.APOLLO_LEGACY).clientPackageLayout(layout).operationPackages(operations).build())
                .withSchemaDirectory(FIXTURE).withOperationDirectory(OPERATIONS).build().generate()
        assert result.diagnostics().findAll { it.isError() }.isEmpty()
        result.files().findAll { it.path().endsWith('.java') && !it.path().endsWith('package-info.java') }.collectEntries {
            def slash = it.path().lastIndexOf('/')
            [(it.path().substring(slash + 1) - '.java'): it.path().substring(0, slash).replace('/', '.')]
        }.sort()
    }
}
