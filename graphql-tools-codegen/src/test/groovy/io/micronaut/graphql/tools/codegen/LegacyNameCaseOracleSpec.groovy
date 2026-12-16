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
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The simple names of the top-level types of the legacy client style (#1012) against the legacy generator, the test oracle of #967: for
 * lowercase and mixed-case SDL names of fragments, operations, inputs and enums, this generator writes the simple names that the legacy
 * generator writes. The tests skip themselves when the oracle is not on the class path.
 */
@IgnoreIf({ !LegacyOracle.available() })
class LegacyNameCaseOracleSpec extends Specification {

    @TempDir Path dir

    static final Path FIXTURE = Paths.get(LegacyNameCaseOracleSpec.getResource('/schema/client-legacy-case').toURI())

    def "the simple names of fragments, operations, inputs and enums are those of the legacy generator"() {
        given:
        def root = Files.createTempDirectory(dir, 'legacy-case')
        Files.copy(FIXTURE.resolve('schema.graphqls'), root.resolve('schema.graphqls'))
        def document = Files.copy(FIXTURE.resolve('ops/ops.graphql'), root.resolve('ops.graphql'))
        def legacy = LegacyOracle.packages(root.resolve('schema.graphqls'), root, [document]).keySet() - 'CustomType'
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').modelPackage('com.example')
                        .clientStyle(ClientStyle.APOLLO_LEGACY).clientPackageLayout(ClientPackageLayout.SPLIT).build())
                .withSchemaDirectory(FIXTURE).withOperationDirectory(FIXTURE.resolve('ops')).build().generate()
        def ours = result.files().findAll { it.path().endsWith('.java') && !it.path().endsWith('package-info.java') }
                .collect { it.path().substring(it.path().lastIndexOf('/') + 1) - '.java' } as Set

        expect:
        legacy.contains('BookDetails')
        legacy.contains('MIxedInput')
        ours == legacy
    }
}
