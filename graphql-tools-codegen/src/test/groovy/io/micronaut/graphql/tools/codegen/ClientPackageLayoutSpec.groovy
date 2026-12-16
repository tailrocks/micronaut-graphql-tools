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
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The package layout of the legacy client style (#1002): the request classes in the model package or in a package that follows the
 * directory of the operation document, the inputs, enums and scalar codecs in a type package, and the fragments in a fragment package.
 */
class ClientPackageLayoutSpec extends Specification {

    @TempDir Path dir

    static final Path FIXTURE = Paths.get(ClientPackageLayoutSpec.getResource('/schema/client-legacy-packages').toURI())

    @Shared List<GeneratedFile> flat
    @Shared List<GeneratedFile> split
    @Shared List<GeneratedFile> source

    def setupSpec() {
        flat = generate(options(ClientPackageLayout.FLAT, OperationPackages.MODEL))
        split = generate(options(ClientPackageLayout.SPLIT, OperationPackages.MODEL))
        source = generate(options(ClientPackageLayout.SPLIT, OperationPackages.SOURCE))
    }

    def "SPLIT matches the golden snapshot"() {
        expect:
        new GoldenFiles().assertMatches('client-legacy-packages-split', split)
    }

    def "SPLIT with SOURCE matches the golden snapshot"() {
        expect:
        new GoldenFiles().assertMatches('client-legacy-packages-source', source)
    }

    def "FLAT is the single package of the legacy style"() {
        expect:
        paths(flat) == ['example/BookFilter.java', 'example/BookInput.java', 'example/BookParts.java', 'example/CreateBookMutation.java',
                        'example/FindBookQuery.java', 'example/Genre.java', 'example/SearchBooksQuery.java', 'example/VersionQuery.java']
    }

    def "SPLIT puts the request classes in the model package, the inputs and enums in the type package and the fragments in the fragment package"() {
        expect:
        paths(split) == ['example/CreateBookMutation.java', 'example/FindBookQuery.java', 'example/SearchBooksQuery.java',
                         'example/VersionQuery.java', 'example/fragment/BookParts.java', 'example/type/BookFilter.java',
                         'example/type/BookInput.java', 'example/type/Genre.java']
    }

    def "SOURCE puts a request class in the package of the directory of its document, and a document at the root stays in the model package"() {
        expect:
        paths(source) == ['example/VersionQuery.java', 'example/fragment/BookParts.java', 'example/mutation/CreateBookMutation.java',
                          'example/query/FindBookQuery.java', 'example/query/SearchBooksQuery.java', 'example/type/BookFilter.java',
                          'example/type/BookInput.java', 'example/type/Genre.java']
    }

    def "every generated package has a package-info"() {
        expect:
        packageInfos(split) == ['example', 'example/fragment', 'example/type']
        packageInfos(source) == ['example', 'example/fragment', 'example/mutation', 'example/query', 'example/type']
    }

    def "the generated sources compile in every layout"() {
        expect:
        ClientCompilation.plain(Files.createTempDirectory(dir, 'layout'), files).success

        where:
        files << [flat, split, source]
    }

    def "the type and fragment packages are options, and the type package holds the scalar codecs"() {
        given:
        def result = generate(options(ClientPackageLayout.SPLIT, OperationPackages.MODEL).toBuilder().typePackage('example.types')
                .fragmentPackage('example.parts').build())

        expect:
        paths(result).findAll { !it.startsWith('example/Find') } == ['example/CreateBookMutation.java', 'example/SearchBooksQuery.java',
                'example/VersionQuery.java', 'example/parts/BookParts.java', 'example/types/BookFilter.java', 'example/types/BookInput.java',
                'example/types/Genre.java']
    }

    def "an operation and a fragment of one simple name collide in FLAT naming the package, and coexist in SPLIT"() {
        given:
        def work = collisionWork('query ProductQuery { product { id ...ProductQuery } }\nfragment ProductQuery on Product { name }')

        when:
        def flatResult = run(options(ClientPackageLayout.FLAT, OperationPackages.MODEL), work.resolve('schema'), work.resolve('ops'))
        def splitResult = run(options(ClientPackageLayout.SPLIT, OperationPackages.MODEL), work.resolve('schema'), work.resolve('ops'))

        then:
        flatResult.diagnostics().findAll { it.isError() }*.code() == ['name-collision']
        flatResult.diagnostics().find { it.isError() }.message().contains('example.ProductQuery')
        splitResult.diagnostics().findAll { it.isError() }.isEmpty()
        paths(splitResult.files()) == ['example/ProductQuery.java', 'example/fragment/ProductQuery.java']
        ClientCompilation.plain(Files.createTempDirectory(dir, 'layout'), splitResult.files()).success
    }

    def "two fragments of one capitalised name collide inside the fragment package"() {
        given:
        def work = collisionWork('query Items { product { ...product } }\nquery Others { product { ...Product } }\n' +
                'fragment product on Product { id }\nfragment Product on Product { name }')

        when:
        def result = run(options(ClientPackageLayout.SPLIT, OperationPackages.MODEL), work.resolve('schema'), work.resolve('ops'))
        def errors = result.diagnostics().findAll { it.isError() }

        then:
        errors*.code() == ['name-collision']
        errors[0].message().contains('example.fragment.Product') && errors[0].message().contains("fragment 'product'") &&
                errors[0].message().contains("fragment 'Product'")
    }

    def "a directory that is not a package name fails naming the document and the segment"() {
        given:
        def work = collisionWork('query Items { product { id } }')
        Files.createDirectories(work.resolve('ops/class'))
        Files.writeString(work.resolve('ops/class/Other.graphql'), 'query Other { product { name } }')
        Files.createDirectories(work.resolve('ops/my-dir'))
        Files.writeString(work.resolve('ops/my-dir/More.graphql'), 'query More { product { name } }')

        when:
        def errors = run(options(ClientPackageLayout.SPLIT, OperationPackages.SOURCE), work.resolve('schema'), work.resolve('ops'))
                .diagnostics().findAll { it.isError() }
        def model = run(options(ClientPackageLayout.SPLIT, OperationPackages.MODEL), work.resolve('schema'), work.resolve('ops'))
                .diagnostics().findAll { it.isError() }

        then:
        errors*.code() == ['invalid-operation-package', 'invalid-operation-package']
        errors.any { it.message().contains('class/Other.graphql') && it.message().contains("segment 'class'") }
        errors.any { it.message().contains('my-dir/More.graphql') && it.message().contains("segment 'my-dir'") }
        model.isEmpty()
    }

    def "the options of the layout need the legacy style, the type and fragment packages need SPLIT, and the string form carries them"() {
        given:
        def legacy = Options.builder().packageName('p').mode(Mode.CLIENT).clientStyle(ClientStyle.APOLLO_LEGACY)

        expect:
        Options.builder().packageName('p').mode(Mode.CLIENT).clientPackageLayout(ClientPackageLayout.SPLIT).build().validate()*.code() ==
                ['invalid-option-combination']
        Options.builder().packageName('p').mode(Mode.CLIENT).operationPackages(OperationPackages.SOURCE).build().validate()*.code() ==
                ['invalid-option-combination']
        Options.builder().packageName('p').clientStyle(ClientStyle.APOLLO_LEGACY).clientPackageLayout(ClientPackageLayout.SPLIT).build()
                .validate()*.optionName().sort() == ['clientPackageLayout', 'clientStyle']
        legacy.typePackage('p.types').build().validate()*.optionName() == ['typePackage']
        legacy.typePackage('').fragmentPackage('p.parts').build().validate()*.optionName() == ['fragmentPackage']
        legacy.fragmentPackage('').clientPackageLayout(ClientPackageLayout.SPLIT).typePackage('p.types').fragmentPackage('p.parts')
                .operationPackages(OperationPackages.SOURCE).build().validate().empty
        legacy.typePackage('1bad').build().validate()*.code().contains('invalid-option-value')
        Options.fromMap([clientPackageLayout: 'split', operationPackages: 'source', typePackage: 'a.b', fragmentPackage: 'a.c']).options()
                .with { [it.clientPackageLayout(), it.operationPackages(), it.typePackage(), it.fragmentPackage()] } ==
                [ClientPackageLayout.SPLIT, OperationPackages.SOURCE, 'a.b', 'a.c']
        Options.fromMap([clientPackageLayout: 'bad']).diagnostics()*.code() == ['invalid-option-value']
        def split = options(ClientPackageLayout.SPLIT, OperationPackages.SOURCE).toBuilder().typePackage('example.types').build()
        split.toMap().subMap(['clientPackageLayout', 'operationPackages', 'typePackage']) ==
                [clientPackageLayout: 'SPLIT', operationPackages: 'SOURCE', typePackage: 'example.types']
        Options.fromMap(split.toMap()).options() == split
        !options(ClientPackageLayout.FLAT, OperationPackages.MODEL).toMap().keySet().any { it in ['clientPackageLayout', 'operationPackages'] }
    }

    def "the effective packages are the model package until the layout is split"() {
        expect:
        options(ClientPackageLayout.FLAT, OperationPackages.MODEL).with { [it.effectiveTypePackage(), it.effectiveFragmentPackage()] } ==
                ['example', 'example']
        options(ClientPackageLayout.SPLIT, OperationPackages.MODEL).with { [it.effectiveTypePackage(), it.effectiveFragmentPackage()] } ==
                ['example.type', 'example.fragment']
    }

    def "the client interface, the scalar codecs and the builders work across the packages"() {
        given:
        def work = Files.createTempDirectory(dir, 'layout')
        Files.createDirectories(work.resolve('schema'))
        Files.createDirectories(work.resolve('ops/query'))
        Files.writeString(work.resolve('schema/schema.graphqls'), '''scalar Date
            type Query { events(range: Range): [Event!]! }
            type Event { id: ID! at: Date! }
            input Range { from: Date to: Date }''')
        Files.writeString(work.resolve('ops/query/Events.graphql'), 'query Events($range: Range) { events(range: $range) { id at } }')
        def options = options(ClientPackageLayout.SPLIT, OperationPackages.SOURCE).toBuilder().generateInterface(true)
                .typeMappings([Date: 'java.time.LocalDate']).scalarWireForms([Date: 'STRING']).build()

        when:
        def result = run(options, work.resolve('schema'), work.resolve('ops'))
        def files = result.files()

        then:
        result.diagnostics().findAll { it.isError() }.isEmpty()
        paths(files) == ['example/Client.java', 'example/query/EventsQuery.java', 'example/type/DateWire.java', 'example/type/Range.java']
        files.find { it.path() == 'example/Client.java' }.content().contains('import example.query.EventsQuery')
        ClientCompilation.plain(Files.createTempDirectory(dir, 'layout'), files).success
    }

    def "two request classes of one simple name are two classes in the packages of SOURCE and collide in one package"() {
        given:
        def work = collisionWork('query Items { product { id } }')
        Files.createDirectories(work.resolve('ops/first'))
        Files.createDirectories(work.resolve('ops/second'))
        Files.writeString(work.resolve('ops/first/FindBook.graphql'), 'query FindBook { product { id } }')
        Files.writeString(work.resolve('ops/second/FindBook.graphql'), 'query FindBookQuery { product { name } }')

        when:
        def source = run(options(ClientPackageLayout.SPLIT, OperationPackages.SOURCE), work.resolve('schema'), work.resolve('ops'))
        def model = run(options(ClientPackageLayout.SPLIT, OperationPackages.MODEL), work.resolve('schema'), work.resolve('ops'))

        then:
        source.diagnostics().findAll { it.isError() }.isEmpty()
        paths(source.files()) == ['example/ItemsQuery.java', 'example/first/FindBookQuery.java', 'example/second/FindBookQuery.java']
        model.diagnostics().findAll { it.isError() }*.code().contains('client-name-collision')
        model.diagnostics().findAll { it.isError() }.every { it.message().contains('example.FindBookQuery') }
    }

    private static Path collisionWork(String document) {
        def work = Files.createTempDirectory('layout')
        Files.createDirectories(work.resolve('schema'))
        Files.createDirectories(work.resolve('ops'))
        Files.writeString(work.resolve('schema/schema.graphqls'), 'type Query { product: Product }\ntype Product { id: ID! name: String! }')
        Files.writeString(work.resolve('ops/Items.graphql'), document)
        work
    }

    private static List<String> paths(List<GeneratedFile> files) {
        files*.path().findAll { it.endsWith('.java') && !it.endsWith('package-info.java') }.sort()
    }

    private static List<String> packageInfos(List<GeneratedFile> files) {
        files*.path().findAll { it.endsWith('package-info.java') }.collect { it - '/package-info.java' }.sort()
    }

    private static Options options(ClientPackageLayout layout, OperationPackages operations) {
        Options.builder().mode(Mode.CLIENT).packageName('example').modelPackage('example').clientStyle(ClientStyle.APOLLO_LEGACY)
                .clientPackageLayout(layout).operationPackages(operations).build()
    }

    private static List<GeneratedFile> generate(Options options) {
        def result = run(options)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private static run(Options options, Path schema = FIXTURE, Path operations = FIXTURE.resolve('ops')) {
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(schema).withOperationDirectory(operations).build().generate()
    }
}
