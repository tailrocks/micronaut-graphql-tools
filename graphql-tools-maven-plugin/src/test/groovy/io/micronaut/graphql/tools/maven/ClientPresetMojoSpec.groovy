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
package io.micronaut.graphql.tools.maven

import io.micronaut.graphql.tools.codegen.ClientPackageLayout
import io.micronaut.graphql.tools.codegen.ClientStyle
import io.micronaut.graphql.tools.codegen.Compatibility
import io.micronaut.graphql.tools.codegen.DeprecatedRequiredInputs
import io.micronaut.graphql.tools.codegen.OperationPackages
import io.micronaut.graphql.tools.codegen.UnmappedScalars
import org.apache.maven.plugin.MojoFailureException
import org.apache.maven.plugin.logging.SystemStreamLog
import org.apache.maven.plugin.testing.MojoRule
import org.junit.Rule
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Collectors

/**
 * The client preset of the parameter {@code compatibility}, {@code GENERATED_TYPES_CLIENT}: the five options that it sets have no default of
 * their own in the plugin, so the preset gives them one, and a value in the configuration wins.
 */
class ClientPresetMojoSpec extends Specification {

    static final String CLIENT = '<mode>CLIENT</mode><packageName>example.library</packageName><modelPackage>example.library</modelPackage><compatibility>GENERATED_TYPES_CLIENT</compatibility>'
    static final String OUTPUT = 'target/generated-sources/graphql-tools/java/example/library/'

    @Rule
    MojoRule rule = new MojoRule()

    @TempDir
    Path dir

    private final List<String> messages = []

    def setup() {
        write('src/main/resources/graphql/schema.graphqls',
                'scalar Moment\ntype Query { book(id: ID!): Book }\ntype Book { id: ID!  title: String!  genre: Genre  published: Moment }\nenum Genre { FANTASY HORROR }\n')
        write('src/main/resources/graphql/GetBook.graphql', 'query GetBook($id: ID!) { book(id: $id) { id title genre published } }\n')
    }

    private void write(String path, String text) {
        def file = dir.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private GenerateMojo mojo(String configuration) {
        def mojo = MojoProject.create(rule, dir, configuration).mojo
        mojo.setLog(new SystemStreamLog() {
            @Override
            void warn(CharSequence content) {
                messages << content.toString()
            }

            @Override
            void error(CharSequence content) {
                messages << content.toString()
            }
        })
        mojo
    }

    private Set<String> generated() {
        def root = dir.resolve(OUTPUT)
        Files.walk(root).withCloseable { paths -> paths.filter { Files.isRegularFile(it) }.collect(Collectors.toList()) }
                .collect { root.relativize(it).toString() } as Set
    }

    def "the preset gives the five options their values, and the configuration leaves them out of the option map"() {
        when:
        def mojo = mojo(CLIENT)
        def options = mojo.options()

        then:
        options.compatibility() == Compatibility.GENERATED_TYPES_CLIENT
        options.clientStyle() == ClientStyle.APOLLO_LEGACY
        options.clientPackageLayout() == ClientPackageLayout.SPLIT
        options.operationPackages() == OperationPackages.SOURCE
        options.unmappedScalars() == UnmappedScalars.OBJECT
        options.deprecatedRequiredInputs() == DeprecatedRequiredInputs.ALLOW
        ['clientStyle', 'clientPackageLayout', 'operationPackages', 'unmappedScalars', 'deprecatedRequiredInputs'].every { !mojo.optionMap().containsKey(it) }
    }

    def "without the preset the five options keep the defaults of the generator"() {
        when:
        def options = mojo('<mode>CLIENT</mode><packageName>example.library</packageName>').options()

        then:
        options.clientStyle() == ClientStyle.DEFAULT
        options.clientPackageLayout() == ClientPackageLayout.FLAT
        options.operationPackages() == OperationPackages.MODEL
        options.unmappedScalars() == UnmappedScalars.ERROR
        options.deprecatedRequiredInputs() == DeprecatedRequiredInputs.ERROR
    }

    def "a value in the configuration wins over the preset, also the value that is the default of the generator"() {
        when:
        def options = mojo(CLIENT + '<clientPackageLayout>FLAT</clientPackageLayout><unmappedScalars>ERROR</unmappedScalars>'
                + '<deprecatedRequiredInputs>ERROR</deprecatedRequiredInputs>').options()

        then:
        options.clientStyle() == ClientStyle.APOLLO_LEGACY
        options.clientPackageLayout() == ClientPackageLayout.FLAT
        options.operationPackages() == OperationPackages.SOURCE
        options.unmappedScalars() == UnmappedScalars.ERROR
        options.deprecatedRequiredInputs() == DeprecatedRequiredInputs.ERROR
    }

    def "the goal generates the client of the preset, and an explicit option changes the output"() {
        when:
        mojo(CLIENT).execute()

        then: 'the legacy request class, the type package of the split layout, the scalar that no mapping gives a class as a warning'
        generated().containsAll(['GetBookQuery.java', 'type/Genre.java'])

        when:
        Files.walk(dir.resolve('target')).sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        mojo(CLIENT + '<clientPackageLayout>FLAT</clientPackageLayout>').execute()

        then:
        generated().containsAll(['GetBookQuery.java', 'Genre.java'])
        !generated().any { it.startsWith('type/') }
    }

    def "an explicit unmapped scalar error is the error of the generator again"() {
        when:
        mojo(CLIENT + '<unmappedScalars>ERROR</unmappedScalars>').execute()

        then:
        thrown(MojoFailureException)
        messages.any { it.contains('unmapped-scalar') && !it.contains('unmapped-scalar-object') }
    }

    def "the preset needs the mode CLIENT"() {
        when:
        mojo('<packageName>example.library</packageName><compatibility>GENERATED_TYPES_CLIENT</compatibility>').execute()

        then:
        thrown(MojoFailureException)
        messages.any { it.contains('invalid-option-combination') && it.contains('needs mode CLIENT') }
    }
}
