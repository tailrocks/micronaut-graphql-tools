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
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The option clientStyle: the legacy style names the request classes by the kind of the operation, nests the variables, the data and
 * the result types in the request class, and reads the whole data object.
 */
class ClientStyleSpec extends Specification {

    @TempDir Path dir

    static final Path FIXTURE = Paths.get(ClientStyleSpec.getResource('/schema/client-legacy').toURI())

    @Shared List<GeneratedFile> legacy

    def setupSpec() {
        legacy = generate(options(ClientStyle.APOLLO_LEGACY))
    }

    def "the request classes are named by the kind, and only an operation that does not end with it gets the suffix"() {
        expect:
        legacy*.path().findAll { it.endsWith('Query.java') || it.endsWith('Mutation.java') }.sort() ==
                ['com/example/model/GetBooksByQuery.java', 'com/example/model/LibraryCreateBookMutation.java',
                 'com/example/model/LibraryFindBookQuery.java']
        !legacy*.path().any { it.contains('GetBooksByQueryQuery') }
    }

    def "the variables, the data and the result types are nested, and the inputs and enums are top-level types of the model package"() {
        when:
        def source = legacy.find { it.path() == 'com/example/model/LibraryFindBookQuery.java' }.content()

        then:
        source.contains('record Variables(')
        source.contains('record Data(')
        source.contains('OperationDescriptor<LibraryFindBookQuery.Variables, LibraryFindBookQuery.Data>')
        !source.contains('String FIELD')
        legacy*.path().findAll { it.endsWith('.java') && !it.endsWith('package-info.java') }.sort() == [
                'com/example/model/BookInput.java', 'com/example/model/Genre.java', 'com/example/model/GetBooksByQuery.java',
                'com/example/model/LibraryCreateBookMutation.java', 'com/example/model/LibraryFindBookQuery.java']
    }

    def "every result record of the legacy style has the component __typename, and the document selects it in every selection set"() {
        when:
        def source = legacy.find { it.path() == 'com/example/model/LibraryFindBookQuery.java' }.content()

        then:
        ['Data', 'Book', 'Author'].every { name -> source.find(/(?s)record $name\(\s+String __typename,/) }
        source.contains('DOCUMENT = "query LibraryFindBook($id:ID!){__typename book(id:$id){__typename id title author{__typename name}}}"')
    }

    def "a legacy enum has rawValue, safeValueOf and the constant \$UNKNOWN, and the default enum keeps UNKNOWN__"() {
        when:
        def enumeration = legacy.find { it.path() == 'com/example/model/Genre.java' }.content()
        def standard = generate(options(null)).find { it.path() == 'com/example/model/Genre.java' }.content()

        then:
        enumeration.contains('FICTION("FICTION")')
        enumeration.contains('$UNKNOWN("$UNKNOWN")')
        enumeration.contains('public String rawValue()')
        enumeration.contains('public static Genre safeValueOf(String rawValue)')
        !enumeration.contains('UNKNOWN__')
        standard.contains('UNKNOWN__')
        !standard.contains('rawValue') && !standard.contains('safeValueOf') && !standard.contains('$UNKNOWN')
    }

    def "the default style selects __typename only where an interface or union needs it"() {
        when:
        def request = generate(options(null)).find { it.path() == 'com/example/model/LibraryFindBook.java' }.content()

        then:
        request.contains('DOCUMENT = "query LibraryFindBook($id:ID!){book(id:$id){id title author{name}}}"')
    }

    def "the root of a subscription takes no __typename in the document, and its data record has the component as a nullable value"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { ok: Int }
            type Subscription { ticked: Tick! }
            type Tick { at: Int! }''')
        Files.writeString(work.resolve('a.graphql'), 'subscription Ticks { ticked { at } }')

        when:
        def result = run(work, ClientStyle.APOLLO_LEGACY)
        def source = result.files().find { it.path() == 'com/example/model/TicksSubscription.java' }.content()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        source.contains('DOCUMENT = "subscription Ticks{ticked{__typename at}}"')
        source.find(/(?s)record Data\(\s+@Nullable String __typename,\s+Ticked ticked/)
        source.find(/(?s)record Ticked\(\s+String __typename,/)
    }

    def "the default style is the style that is not set"() {
        expect:
        Options.builder().build().clientStyle() == ClientStyle.DEFAULT
        generate(options(ClientStyle.DEFAULT))*.content() == generate(options(null))*.content()
        generate(options(null))*.path().any { it.endsWith('LibraryFindBookVariables.java') }
    }

    def "the style is validated, read in any case, and written in the string form"() {
        expect:
        Options.builder().packageName('p').clientStyle(ClientStyle.APOLLO_LEGACY).build().validate()*.code() == ['invalid-option-combination']
        Options.builder().packageName('p').mode(Mode.CLIENT).clientStyle(ClientStyle.APOLLO_LEGACY).build().validate().empty
        Options.fromMap([clientStyle: 'apollo_legacy']).options().clientStyle() == ClientStyle.APOLLO_LEGACY
        Options.fromMap([clientStyle: 'bad']).diagnostics()*.code() == ['invalid-option-value']
        options(ClientStyle.APOLLO_LEGACY).toMap().clientStyle == 'APOLLO_LEGACY'
        !options(null).toMap().containsKey('clientStyle')
        Options.fromMap(options(ClientStyle.APOLLO_LEGACY).toMap()).options() == options(ClientStyle.APOLLO_LEGACY)
    }

    def "a request class that has the name of a schema type, or of another request class, fails with client-name-collision"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { book: LibraryFindBookQuery, other: Int }
            type LibraryFindBookQuery { id: ID! }''')
        Files.writeString(work.resolve('a.graphql'), 'query LibraryFindBook { book { id } }\nquery LibraryFindBookQuery { other }')

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }

        then:
        found.size() >= 2
        found*.message().every { it.contains('LibraryFindBookQuery') }
        found*.message().any { it.contains('schema type') }
        found*.message().any { it.contains('both generate the request class') }
    }

    def "an input type named Builder fails with client-name-collision in the legacy style only"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { find(filter: Outer): Int }
            input Outer { inner: Builder }
            input Builder { id: ID! }''')
        Files.writeString(work.resolve('a.graphql'), 'query Find($filter: Outer) { find(filter: $filter) }')

        when:
        def legacy = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }
        def plain = run(work, null).diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        legacy.size() == 1
        legacy[0].message().contains("'Builder'")
        legacy[0].message().contains('nested Builder')
        plain.isEmpty()
    }

    def "a field named like another field plus Input fails with client-name-collision in the legacy style only"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { find(filter: Pair, name: String, nameInput: String): Int }
            input Pair { name: String, nameInput: String }''')
        Files.writeString(work.resolve('a.graphql'), 'query Find($filter: Pair, $name: String, $nameInput: String) { find(filter: $filter, name: $name, nameInput: $nameInput) }')

        when:
        def legacy = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }
        def plain = run(work, null).diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        legacy.size() == 2
        legacy.every { it.message().contains("'name' and 'nameInput'") }
        plain.isEmpty()
    }

    def "setter clashes between a field and the same field plus Input are judged by presence"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), "type Query { find(filter: ${input}): Int }\ninput ${input} { ${fields} }")
        Files.writeString(work.resolve('a.graphql'), "query Find(\$filter: ${input}) { find(filter: \$filter) }")

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }

        then:
        found.size() == count

        where:
        input   | fields                                           | count
        'PairA' | 'name: String, nameInput: String!'               | 1
        'PairB' | 'name: String!, nameInput: String!'              | 0
        'PairC' | 'name: String, nameInput: String'                | 1
        'PairD' | 'name: String! = "x", nameInput: String'         | 1
        'PairE' | 'name: String, nameInput: String, builder: Int'  | 0
        'PairF' | 'name: String!, nameInput: String'               | 0
    }

    def "setter clashes between a field and the same field plus IfNotNull are judged by presence"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), "type Query { find(filter: ${input}): Int }\ninput ${input} { ${fields} }")
        Files.writeString(work.resolve('a.graphql'), "query Find(\$filter: ${input}) { find(filter: \$filter) }")

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }
        def plain = run(work, null).diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        found.size() == count
        found.every { it.message().contains('nameIfNotNull') }
        plain.isEmpty()

        where:
        input   | fields                                                   | count
        'PairA' | 'name: String, nameIfNotNull: String!'                   | 1
        'PairB' | 'name: String!, nameIfNotNull: String!'                  | 0
        'PairC' | 'name: String, nameIfNotNull: String'                    | 1
        'PairD' | 'name: String! = "x", nameIfNotNull: String'             | 1
        'PairE' | 'name: String, nameIfNotNull: String, builder: Int'      | 0
        'PairF' | 'name: String!, nameIfNotNull: String'                   | 0
    }

    def "a field whose name plus Input and plus IfNotNull are both siblings fails once for each setter"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { find(filter: Pair): Int }
            input Pair { name: String, nameInput: String, nameIfNotNull: String }''')
        Files.writeString(work.resolve('a.graphql'), 'query Find($filter: Pair) { find(filter: $filter) }')

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }

        then:
        found.size() == 2
        found.count { it.message().contains("'name' and 'nameInput'") } == 1
        found.count { it.message().contains("'name' and 'nameIfNotNull'") } == 1
    }

    def "an operation whose variables name and nameIfNotNull may be left out fails with client-name-collision"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), 'type Query { find(name: String, nameIfNotNull: String): Int }')
        Files.writeString(work.resolve('a.graphql'), 'query Find($name: String, $nameIfNotNull: String) { find(name: $name, nameIfNotNull: $nameIfNotNull) }')

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }

        then:
        found.size() == 1
        found[0].message().contains("The variables 'name' and 'nameIfNotNull'")
    }

    def "setter clash diagnostics name the field once and are in a stable order"() {
        given:
        def keys = ['zeta', 'mu', 'alpha', 'omega', 'delta', 'kappa', 'beta', 'sigma', 'gamma', 'theta', 'lambda', 'epsilon']
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), 'type Query { find(filter: Pair): Int }\ninput Pair { ' + keys.collect { "${it}: String, ${it}Input: String" }.join(', ') + ' }')
        Files.writeString(work.resolve('a.graphql'), 'query Find($filter: Pair) { find(filter: $filter) }')

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }

        then:
        found.size() == keys.size()
        found.collect { (it.message() =~ /^The fields '(\w+)'/)[0][1] } == keys.sort(false)
    }

    def "an operation whose variables name and nameInput may be left out fails with client-name-collision"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), 'type Query { find(name: String, nameInput: String): Int }')
        Files.writeString(work.resolve('a.graphql'), 'query Find($name: String, $nameInput: String) { find(name: $name, nameInput: $nameInput) }')

        when:
        def found = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }

        then:
        found.size() == 1
        found[0].message().contains("The variables 'name' and 'nameInput'")
    }

    def "an enum type named Builder fails with client-name-collision in the legacy style only"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { find(filter: Outer): Int }
            input Outer { kind: Builder }
            enum Builder { A B }''')
        Files.writeString(work.resolve('a.graphql'), 'query Find($filter: Outer) { find(filter: $filter) }')

        when:
        def legacy = run(work, ClientStyle.APOLLO_LEGACY).diagnostics().findAll { it.code() == 'client-name-collision' }
        def plain = run(work, null).diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        legacy.size() == 1
        legacy[0].message().contains("enum type 'Builder'")
        legacy[0].message().contains('nested Builder')
        plain.isEmpty()
    }

    def "#kind types named #name keep generating in the legacy style"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        def declaration = kind == 'input' ? "input $name { id: ID! }" : "enum $name { A B }"
        Files.writeString(work.resolve('schema.graphqls'), "type Query { find(filter: Outer): Int }\ninput Outer { inner: $name }\n$declaration")
        Files.writeString(work.resolve('a.graphql'), 'query Find($filter: Outer) { find(filter: $filter) }')

        when:
        def result = run(work, ClientStyle.APOLLO_LEGACY)

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        new JavaInMemoryCompiler().compile(result.files()).isEmpty()

        where:
        [kind, name] << [['input', 'enum'], ['BuilderInput', 'Variables', 'Data', 'Error', 'Field']].combinations()
    }

    def "a selection whose name is taken by the request class gets the next counter"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-style')
        Files.writeString(work.resolve('schema.graphqls'), '''type Query { data: Box, variables: Box, builder: Box, ok: Box }
            type Box { id: ID! }''')
        Files.writeString(work.resolve('a.graphql'), 'query Reserved { data { id } variables { id } builder { id } ok { id } }\nquery Fine { ok { id } }')

        when:
        def result = run(work, ClientStyle.APOLLO_LEGACY)
        def source = result.files().find { it.path() == 'com/example/model/ReservedQuery.java' }.content()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        ['Data', 'Data1', 'Variables', 'Variables1', 'Builder1', 'Ok'].every { source.contains(" record $it(") }
        source.contains('Data1 data')
        source.contains('Variables1 variables')
        source.contains('Builder1 builder')
    }

    private static Options options(ClientStyle style) {
        def builder = Options.builder().mode(Mode.CLIENT).packageName('com.example')
        style == null ? builder.build() : builder.clientStyle(style).build()
    }

    private static List<GeneratedFile> generate(Options options) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(FIXTURE).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private static run(Path dir, ClientStyle style) {
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options(style))
                .withSchemaDirectory(dir).build().generate()
    }
}
