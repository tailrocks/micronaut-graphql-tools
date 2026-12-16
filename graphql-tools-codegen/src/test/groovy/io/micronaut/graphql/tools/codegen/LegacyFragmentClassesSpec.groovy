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
import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * A fragment of the legacy client style is one class in the fragment package (#1001): it is shared by every operation that spreads it, its
 * nested result types are named as those of a request class, and a nested type that spreads fragments has a nested {@code Fragments}. The
 * differential test compares the nested names with the legacy generator, the test oracle of #967, and skips itself when it is not on the
 * class path; the golden snapshot and the decode tests need no oracle. The replies come from an embedded server.
 */
class LegacyFragmentClassesSpec extends Specification {

    @TempDir Path dir
    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(LegacyFragmentClassesSpec.getResource('/schema/client-legacy-fragment-classes').toURI())

    // the types that the shapes of the request class and the fragment class own: the response mappers of the legacy classes, and the
    // holders and the decoders that this generator nests
    static final Set<String> SHAPES = ['Builder', 'Variables', 'Mapper', 'Fragments', 'Wire', 'Reader'] as Set

    static final Map ITEM = [__typename: 'Item', id: 'i1', name: 'Dune', owner: [__typename: 'Owner', name: 'Ann'],
                             next: [__typename: 'Node', id: 'n9'], tags: [[__typename: 'Tag', label: 'classic']]]
    static final Map SHELF = [__typename: 'Shelf', id: 's1', name: 'Classics', items: [ITEM], owner: [__typename: 'Owner', name: 'Bob'],
                              nodes: [[__typename: 'Node', id: 'n1', next: [__typename: 'Node', id: 'n2']]], node: [__typename: 'Node', id: 'n3'],
                              featured: [__typename: 'Item', id: 'i1', name: 'Dune', next: null, tags: []]]

    // the reply as text, and the text as a Java string literal
    static String json(Object value) {
        if (value instanceof Map) {
            return '{' + value.collect { key, entry -> "\"$key\":${json(entry)}" }.join(',') + '}'
        }
        if (value instanceof List) {
            return '[' + value.collect { json(it) }.join(',') + ']'
        }
        value == null ? 'null' : "\"$value\"".toString()
    }

    static String quoted(String text) {
        '"' + text.replace('\\', '\\\\').replace('"', '\\"') + '"'
    }

    static final String STUB = '''
        package com.example;

        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;

        @Controller("/graphql")
        public class Stub {
            private static final String SHELF = %s;
            private static final String ITEM = %s;

            private static String data(String field) {
                return "{\\"data\\":{\\"__typename\\":\\"Query\\"," + field + "}}";
            }

            @Post(produces = "application/json")
            public String post(@Body String body) {
                if (body.contains("\\"operationName\\":\\"GetShelves\\"")) {
                    return data("\\"shelves\\":[" + SHELF + "]");
                }
                if (body.contains("\\"operationName\\":\\"FindFound\\"")) {
                    return data("\\"find\\":[" + ITEM + "," + SHELF + "]");
                }
                return data("\\"shelf\\":" + SHELF);
            }
        }
    '''.stripIndent().formatted(quoted(json(SHELF)), quoted(json(ITEM)))

    static final String HOLDER = '''
        package com.example;

        import io.micronaut.graphql.tools.client.GraphQLHttpClient;
        import io.micronaut.graphql.tools.client.annotation.GraphQLClient;
        import jakarta.inject.Inject;
        import jakarta.inject.Singleton;

        @Singleton
        public class Holder {
            @Inject
            @GraphQLClient("stub")
            public GraphQLHttpClient http;
        }
    '''

    // a helper typed with a nested type of the fragment class: it takes the value from every operation that spreads the fragment
    static final String HELPER = '''
        package com.example;

        import com.example.model.fragment.ShelfParts;

        public final class Helper {
            private Helper() {
            }

            public static String describe(ShelfParts.Item item) {
                return item.name() + " of " + item.owner().name();
            }
        }
    '''

    @Shared List<GeneratedFile> files
    @Shared ClientCompilation.Result compiled
    @Shared def context
    @Shared def loader
    @Shared ClassLoader previous

    def setupSpec() {
        files = generate(FIXTURE, ClientPackageLayout.SPLIT)
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'legacy-fragment-classes'), files, ['com/example/Stub.java': STUB,
                'com/example/Holder.java': HOLDER, 'com/example/Helper.java': HELPER], FIXTURE)
        assert compiled.success: compiled.toString()
        loader = compiled.isolated('codegen.client.server.classpath')
        previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def application = loader.loadClass('io.micronaut.context.ApplicationContext')
        def server = application.run(loader.loadClass('io.micronaut.runtime.server.EmbeddedServer'), ['micronaut.server.port': -1])
        context = server.applicationContext.tap {
            it.environment.addPropertySource(loader.loadClass('io.micronaut.context.env.PropertySource')
                    .of(['micronaut.http.services.stub.url': "http://localhost:${server.port}".toString()]))
        }
    }

    def cleanupSpec() {
        context?.close()
        Thread.currentThread().contextClassLoader = previous
    }

    def "the golden snapshot of the fragment classes and of the selections that spread them"() {
        expect:
        new GoldenFiles().assertMatches('client-legacy-fragment-classes', files)
    }

    def "the fragments are classes of the fragment package, and no fragment has an interface or a record in a request class"() {
        expect:
        files*.path().findAll { it.contains('/fragment/') && !it.endsWith('package-info.java') }.sort() == [
                'com/example/model/fragment/Aliased.java', 'com/example/model/fragment/Item.java', 'com/example/model/fragment/ItemParts.java',
                'com/example/model/fragment/Owner.java', 'com/example/model/fragment/RepeatedOwners.java',
                'com/example/model/fragment/ShelfBasics.java', 'com/example/model/fragment/ShelfDetails.java',
                'com/example/model/fragment/ShelfParts.java', 'com/example/model/fragment/Wrapper.java']
        files.find { it.path() == 'com/example/model/fragment/ShelfParts.java' }.content().contains('public record ShelfParts(')
        files.findAll { it.path().endsWith('Query.java') }.every { !it.content().contains('implements com.example.model') }
    }

    def "the generated sources also compile against the documented class path of the generated client"() {
        when:
        def plain = ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragment-classes-plain'), files)

        then:
        plain.success
        plain.errors.isEmpty()
    }

    @IgnoreIf({ !LegacyOracle.available() })
    def "the nested type names of every fragment class are the names of the legacy generator"() {
        given:
        def root = Files.createTempDirectory(dir, 'legacy-fragment-classes')
        Files.copy(FIXTURE.resolve('schema.graphqls'), root.resolve('schema.graphqls'))
        def documents = Files.list(FIXTURE.resolve('ops')).sorted().toList().collect { Files.copy(it, root.resolve(it.fileName.toString())) }
        def legacy = LegacyOracle.fragmentNames(root.resolve('schema.graphqls'), root, documents)
        def ours = nested('/fragment/')

        expect:
        legacy.keySet() == ['Aliased', 'Item', 'ItemParts', 'Owner', 'RepeatedOwners', 'ShelfBasics', 'ShelfDetails', 'ShelfParts', 'Wrapper'] as Set
        ours.keySet() == legacy.keySet()
        ours.every { fragment, names -> names.sort(false) == (legacy[fragment] - fragment).findAll { !SHAPES.contains(it) }.sort(false) }
        ours.ShelfParts.containsAll(['Item', 'Owner', 'Owner1', 'Node', 'Next', 'Node1', 'Featured', 'AsItem', 'AsShelf', 'AsFound'])
        ours.RepeatedOwners.containsAll(['Owner', 'Owner1', 'Owner2', 'Owner3', 'Lead'])
        ours.Item == ['Item1']
    }

    @IgnoreIf({ !LegacyOracle.available() })
    def "the nested type names of every operation are still the names of the legacy generator"() {
        given:
        def documents = Files.list(FIXTURE.resolve('ops')).sorted().toList()
        def legacy = LegacyOracle.nestedNames(FIXTURE.resolve('schema.graphqls'), documents)
        def ours = nested('Query.java')

        expect:
        ours.keySet() == legacy.keySet()
        // a selection that several fragments merge keeps nested types of its own here, where the legacy generator has the holder only
        ours.findAll { it.key != 'GetRepeatsQuery' }.every { request, names ->
            names.sort(false) == (legacy[request] - request).findAll { !SHAPES.contains(it) }.sort(false)
        }
    }

    def "two operations that spread one fragment return the same class, and one helper typed with a nested type takes the value of both"() {
        given:
        def helper = loader.loadClass('com.example.Helper').getMethod('describe', loader.loadClass('com.example.model.fragment.ShelfParts$Item'))

        when:
        def one = run('GetShelf', ['s1']).shelf()
        def two = run('GetShelves', []).shelves()[0]

        then:
        one.fragments().shelfParts().class.name == 'com.example.model.fragment.ShelfParts'
        two.fragments().shelfParts().class == one.fragments().shelfParts().class
        one.items()[0].class.name == 'com.example.model.fragment.ShelfParts$Item'
        two.items()[0].class == one.items()[0].class
        helper.invoke(null, one.items()[0]) == 'Dune of Ann'
        helper.invoke(null, two.fragments().shelfParts().items()[0]) == 'Dune of Ann'
        one.fragments().shelfParts() == two.fragments().shelfParts()
    }

    def "a fragment spread inside a fragment, inside a list and inside an abstract selection reads from the same object"() {
        when:
        def shelf = run('GetShelf', ['s1']).shelf()
        def parts = shelf.fragments().shelfParts()
        def item = parts.items()[0]

        then: 'the plain accessors of the selection still work'
        shelf.id() == 's1'
        shelf.items()[0].name() == 'Dune'
        shelf.owner().name() == 'Bob'
        shelf.nodes()[0].next().id() == 'n2'
        shelf.node().id() == 'n3'

        and: 'the fragment of the selection holds the same values'
        parts.id() == 's1'
        parts.owner().name() == 'Bob'
        parts.nodes()[0].id() == 'n1'
        parts.node().id() == 'n3'

        and: 'the fragment that a nested type of the fragment spreads is read from the same object'
        item.class.name == 'com.example.model.fragment.ShelfParts$Item'
        item.fragments().itemParts().name() == 'Dune'
        item.fragments().itemParts().next().id() == 'n9'
        item.fragments().itemParts().tags()[0].label() == 'classic'
        item.fragments().class.name == 'com.example.model.fragment.ShelfParts$Item$Fragments'
        shelf.fragments().shelfParts().items().get(0).fragments().itemParts().name() == 'Dune'

        and: 'the fragment that a member of an abstract selection spreads is read from the same object'
        parts.featured().class.name == 'com.example.model.fragment.ShelfParts$AsItem'
        parts.featured().fragments().itemParts().tags() == []
        parts.featured().name() == 'Dune'
    }

    def "a fragment that spreads fragments itself has a holder of its own"() {
        when:
        def details = run('GetDetails', ['s1']).shelf()

        then:
        details.name() == 'Classics'
        details.fragments().shelfDetails().name() == 'Classics'
        details.fragments().shelfDetails().fragments().shelfParts().items()[0].fragments().itemParts().name() == 'Dune'
        details.fragments().shelfDetails().fragments().class.name == 'com.example.model.fragment.ShelfDetails$Fragments'
        details.fragments().shelfDetails().items()[0].class.name == 'com.example.model.fragment.ShelfParts$Item'
    }

    def "a fragment spread inside the members of a union is read by the record of the member"() {
        when:
        def found = run('FindFound', ['x']).find()

        then:
        found[0].class.name == 'com.example.model.FindFoundQuery$AsItem'
        found[0].fragments().itemParts().name() == 'Dune'
        found[1].class.name == 'com.example.model.FindFoundQuery$AsShelf'
        found[1].fragments().shelfParts().items()[0].fragments().itemParts().tags()[0].label() == 'classic'
    }

    def "a record that has a holder is written without it"() {
        given:
        def mapper = context.getBean(loader.loadClass('io.micronaut.json.JsonMapper'))

        expect:
        mapper.writeValueAsString(run('GetShelf', ['s1']).shelf().items()[0]).contains('"name":"Dune"')
        !mapper.writeValueAsString(run('GetShelf', ['s1']).shelf().items()[0]).contains('fragments')
    }

    def "a fragment that spreads a fragment keeps the names of its decoder and holder for itself, and the selections that want them get a counter"() {
        when:
        def result = generateCase('''
            fragment Basics on Shelf { id }
            fragment Parts on Shelf { ...Basics wire: owner { name } reader: owner { name } items { fragments: owner { name } } }
            query Shelves($id: ID!) { shelf(id: $id) { ...Parts } }
        ''')
        def source = result.files().find { it.path() == 'com/example/model/Parts.java' }.content()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        ['Wire1', 'Reader1', 'Fragments1'].every { source.contains("public record $it(") }
        ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragment-classes-helpers'), result.files()).success
    }

    def "two fragments with one capitalised name in one package are a name collision that names the package and both fragments"() {
        when:
        def result = generateCase('''
            fragment product on Shelf { id }
            fragment Product on Shelf { name }
            query Twice($id: ID!) { shelf(id: $id) { ...product ...Product } }
        ''')
        def errors = result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR && it.code() == Diagnostic.NAME_COLLISION }

        then:
        errors.size() == 1
        errors[0].message().contains('com.example.model.Product')
        errors[0].message().contains("fragment 'product'")
        errors[0].message().contains("fragment 'Product'")
    }

    def "a fragment whose class name is the name of a generated type of the same package is a name collision"() {
        when:
        def result = generateCase('''
            fragment GetShelfQuery on Shelf { id }
            query GetShelf($id: ID!) { shelf(id: $id) { ...GetShelfQuery } }
        ''')
        def errors = result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        errors.any { it.code() == Diagnostic.NAME_COLLISION && it.message().contains('com.example.model.GetShelfQuery') }
    }

    def "the same two fragments are no collision when one is in the fragment package of a split layout and the other is not"() {
        when:
        def result = generateCase('''
            fragment ShelfQuery on Shelf { id }
            query Shelf($id: ID!) { shelf(id: $id) { ...ShelfQuery } }
        ''', ClientPackageLayout.SPLIT)

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files().any { it.path() == 'com/example/model/fragment/ShelfQuery.java' }
    }

    private Map<String, List<String>> nested(String pattern) {
        files.findAll { it.path().contains(pattern) || it.path().endsWith(pattern) }.findAll { !it.path().endsWith('package-info.java') }.collectEntries {
            [(it.path().substring(it.path().lastIndexOf('/') + 1) - '.java'): (it.content() =~ /(?m)^    (?:public |static |final |sealed |abstract )*(?:record|interface|class) (\w+)/).collect { it[1] }.findAll { !SHAPES.contains(it) }]
        }
    }

    private static List<GeneratedFile> generate(Path directory, ClientPackageLayout layout) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY)
                        .clientPackageLayout(layout).generateInterface(true).clientId('stub').clientSchema('models').build())
                .withSchemaDirectory(directory).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.WARNING }.isEmpty()
        result.files()
    }

    private static GenerationResult generateCase(String operations, ClientPackageLayout layout = ClientPackageLayout.FLAT) {
        Path work = Files.createTempDirectory('legacy-fragment-classes-cases')
        Files.writeString(work.resolve('schema.graphqls'), Files.readString(FIXTURE.resolve('schema.graphqls')))
        Files.writeString(Files.createDirectories(work.resolve('ops')).resolve('case.graphql'), operations)
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY)
                        .clientPackageLayout(layout).build())
                .withSchemaDirectory(work).build().generate()
    }

    private run(String name, List arguments) {
        def http = context.getBean(loader.loadClass('com.example.Holder')).http
        def request = "com.example.model.${name}Query".toString()
        def values = loader.loadClass(request + '$Variables').getConstructors()[0].newInstance(arguments as Object[])
        def constructor = loader.loadClass(request).getConstructors().find { it.parameterCount == 1 }
        http.executeBlocking(constructor.newInstance(values)).data()
    }
}
