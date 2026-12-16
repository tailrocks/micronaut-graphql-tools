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
import io.micronaut.graphql.tools.codegen.schema.ClientIdentifiers
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The Java names of the client code for a name that is a Java keyword or starts with a capital letter: the identifier rule, the
 * golden output, the compilation of the output and the wire names in a round trip.
 */
class ClientIdentifierSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientIdentifierSpec.getResource('/schema/client-identifiers').toURI())

    @TempDir Path dir

    @Shared List<GeneratedFile> files
    @Shared ClientCompilation.Result checked

    def setupSpec() {
        files = generate(FIXTURE)
    }

    def "a keyword gets a trailing underscore, a capital first letter becomes lower case, and other names are unchanged"() {
        expect:
        ClientIdentifiers.of(name) == identifier
        ClientIdentifiers.renamed(name) == (name != identifier)

        where:
        name         | identifier
        'case'       | 'case_'
        'class'      | 'class_'
        'default'    | 'default_'
        'true'       | 'true_'
        '_'          | '__'
        'OrderId'    | 'orderId'
        'ID'         | 'iD'
        'Class'      | 'class_'
        'orderId'    | 'orderId'
        'record'     | 'record'
        'name'       | 'name'
    }

    def "the generated names match the golden snapshot"() {
        expect:
        new GoldenFiles().assertMatches('client-identifiers', files)
    }

    def "the generated sources compile"() {
        when:
        def result = ClientCompilation.plain(dir, files)

        then:
        result.success
        result.errors.empty
    }

    def "the wire name is the SDL name for a variable, an input field and a result field"() {
        given:
        def loader = compilation().isolated()
        def contextLoader = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').builder().classLoader(loader).start()
        def mapper = context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper'))
        def variables = loader.loadClass('com.example.model.FindVariables')
        def input = loader.loadClass('com.example.model.ItemInput')
        def value = loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
        def result = loader.loadClass('com.example.model.FindFind')

        expect: 'a variable'
        variables.recordComponents*.name == ['case_', 'orderId']
        mapper.writeValueAsString(variables.getConstructors()[0].newInstance(value.of(1), value.of('o'))) == '{"case":1,"OrderId":"o"}'

        and: 'an input field'
        input.recordComponents*.name == ['case_', 'class_', 'orderId', 'iD']
        mapper.writeValueAsString(input.getConstructors()[0].newInstance('c', value.omitted(), value.of('o'), value.of('i'))) ==
                '{"case":"c","OrderId":"o","ID":"i"}'

        and: 'a result field'
        def item = mapper.readValue('{"case":"c","class":2,"default":true,"OrderId":"o","ID":"i","label":"l"}', result)
        item.case_() == 'c'
        item.class_() == 2
        item.default_() == true
        item.orderId() == 'o'
        item.iD() == 'i'
        item.label() == 'l'

        cleanup:
        context?.close()
        Thread.currentThread().contextClassLoader = contextLoader
    }

    def "two names that become equal fail with client-name-collision naming both"() {
        given:
        Path schema = dir.resolve('schema')
        Files.createDirectories(schema)
        Files.writeString(schema.resolve('schema.graphqls'), '''
            type Query { find(a: In, b: Int, c: Int): Item }
            type Item { Class: Int class: Int OrderId: ID orderId: ID name: String }
            input In { Class: Int class: Int }
        ''')
        Files.writeString(schema.resolve('ops.graphql'), 'query Q($Class: Int, $class: Int) { find(b: $Class, c: $class) { Class class orderId OrderId } }')

        when:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(dir.resolve('out')).withSchemaDirectory(schema).withOptions(options())
                .build().generate()
        def errors = result.diagnostics().findAll { it.code() == Diagnostic.CLIENT_NAME_COLLISION }

        then:
        errors.size() == 3
        errors.every { it.message().contains("'Class'") && it.message().contains("'class'") && it.message().contains('class_') } ||
                errors.any { it.message().contains("'OrderId'") && it.message().contains("'orderId'") }
        errors.any { it.message().contains('variables') }
        errors.any { it.message().contains('fields') }
        result.diagnostics().every { it.code() == Diagnostic.CLIENT_NAME_COLLISION }
    }

    private ClientCompilation.Result compilation() {
        if (checked == null) {
            checked = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-identifiers'), files, [:], FIXTURE)
        }
        checked
    }

    private static List<GeneratedFile> generate(Path schema) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withSchemaDirectory(schema)
                .withOptions(options()).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private static Options options() {
        Options.builder().mode(Mode.CLIENT).packageName('com.example').generateInterface(true).build()
    }
}
