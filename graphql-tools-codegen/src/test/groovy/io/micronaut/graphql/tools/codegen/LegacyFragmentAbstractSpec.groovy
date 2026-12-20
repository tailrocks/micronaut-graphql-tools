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
 * A fragment of the legacy client style on an interface or a union is a sealed interface of the fragment package with one nested member for
 * each type condition, named {@code As} and the type of the condition, and one for the other types (#985). The differential test compares the
 * member names with the legacy generator, the test oracle of #967, and skips itself when it is not on the class path; the golden snapshot and the
 * decode tests need no oracle. The replies come from an embedded server.
 */
class LegacyFragmentAbstractSpec extends Specification {

    @TempDir Path dir
    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(LegacyFragmentAbstractSpec.getResource('/schema/client-legacy-fragment-abstract').toURI())

    // the types that the shapes of the request class and the fragment own: the response mappers of the legacy classes, and the holders and the
    // decoders that this generator nests
    static final Set<String> SHAPES = ['Builder', 'Variables', 'Mapper', 'Fragments', 'Wire', 'Reader'] as Set

    static final String STUB = '''
        package com.example;

        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;

        @Controller("/graphql")
        public class Stub {
            private static final String BOOK = "{\\"__typename\\":\\"Book\\",\\"id\\":\\"b\\",\\"title\\":\\"Dune\\",\\"pages\\":412,"
                    + "\\"author\\":{\\"__typename\\":\\"Author\\",\\"name\\":\\"Herbert\\"}}";
            private static final String AUTHOR = "{\\"__typename\\":\\"Author\\",\\"id\\":\\"a\\",\\"name\\":\\"Herbert\\"}";
            private static final String MAGAZINE = "{\\"__typename\\":\\"Magazine\\",\\"id\\":\\"m\\",\\"title\\":\\"Wired\\",\\"issue\\":7}";

            private static String data(String field) {
                return "{\\"data\\":{\\"__typename\\":\\"Query\\"," + field + "}}";
            }

            @Post(produces = "application/json")
            public String post(@Body String body) {
                if (body.contains("\\"operationName\\":\\"Search\\"")) {
                    return data("\\"search\\":[" + BOOK + "," + AUTHOR + "," + MAGAZINE + "]");
                }
                if (body.contains("\\"operationName\\":\\"GetLibrary\\"")) {
                    return data("\\"library\\":{\\"__typename\\":\\"Library\\",\\"name\\":\\"City\\",\\"featured\\":" + BOOK + "}");
                }
                String node = body.contains("\\"b\\"") ? BOOK : body.contains("\\"a\\"") ? AUTHOR : MAGAZINE;
                return data("\\"node\\":" + node);
            }
        }
    '''.stripIndent()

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

    // a caller that reaches the members of the fragment with a pattern
    static final String HELPER = '''
        package com.example;

        import com.example.model.fragment.NodeDetails;
        import com.example.model.fragment.SearchDetails;

        public final class Helper {
            private Helper() {
            }

            public static String title(SearchDetails details) {
                if (details instanceof SearchDetails.AsBook book) {
                    return book.title();
                }
                return "none (" + details.__typename() + ")";
            }

            public static String describe(NodeDetails details) {
                if (details instanceof NodeDetails.AsBook book) {
                    return details.id() + " " + book.title() + " by " + book.author().name();
                }
                if (details instanceof NodeDetails.AsAuthor author) {
                    return details.id() + " " + author.name();
                }
                return details.id();
            }
        }
    '''

    @Shared List<GeneratedFile> files
    @Shared ClientCompilation.Result compiled
    @Shared def context
    @Shared def loader
    @Shared ClassLoader previous

    def setupSpec() {
        files = generate(FIXTURE)
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'legacy-fragment-abstract'), files, ['com/example/Stub.java': STUB,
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

    def "the golden snapshot of the fragments on an abstract type and of the selections that spread them"() {
        expect:
        new GoldenFiles().assertMatches('client-legacy-fragment-abstract', files)
    }

    def "a fragment with type-specific selections on an abstract type is a sealed interface of the fragment package, and the others stay records"() {
        given:
        def source = { String name -> files.find { it.path() == "com/example/model/fragment/${name}.java" }.content() }

        expect:
        ['SearchDetails', 'NodeDetails', 'TitledDetails'].every { source(it).contains("public sealed interface $it permits $it.") }
        source('SearchDetails').contains('String __typename();')
        source('NodeDetails').contains('String id();')
        source('NodeId').contains('public record NodeId(')
        source('WithSpread').contains('public sealed interface WithSpread')
        files.findAll { it.path().endsWith('Query.java') }.every { !it.content().contains('implements com.example.model') }
    }

    def "the fallback member of every sealed interface, in the selections and in the fragments, implements OtherType and the other members do not"() {
        given:
        def selections = compiled.otherTypeMembers(loader)

        expect:
        selections.size() == 9
        selections.every { it.marked.size() == 1 && it.marked.first().startsWith('As') }
        selections.every { it.unmarked.size() >= 1 }
    }

    def "the generated sources also compile against the documented class path of the generated client"() {
        when:
        def plain = ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragment-abstract-plain'), files)

        then:
        plain.success
        plain.errors.isEmpty()
    }

    @IgnoreIf({ !LegacyOracle.available() })
    def "the members of every fragment on an abstract type are the members of the legacy generator, for a union, an interface and a condition on an interface"() {
        given:
        def root = Files.createTempDirectory(dir, 'legacy-fragment-abstract')
        Files.copy(FIXTURE.resolve('schema.graphqls'), root.resolve('schema.graphqls'))
        def documents = Files.list(FIXTURE.resolve('ops')).sorted().toList().collect { Files.copy(it, root.resolve(it.fileName.toString())) }
        def legacy = LegacyOracle.fragmentMembers(root.resolve('schema.graphqls'), root, documents)
        def ours = nested('/fragment/').findAll { legacy.containsKey(it.key) }

        expect:
        legacy.keySet() == ['NodeDetails', 'SearchDetails', 'TitledDetails', 'WithSpread'] as Set
        ours.keySet() == legacy.keySet()
        ours.every { fragment, names -> names == (legacy[fragment] - fragment).findAll { !SHAPES.contains(it) } }
        ours.SearchDetails == ['AsBook', 'AsSearchResult']
        ours.NodeDetails == ['AsBook', 'Author', 'AsAuthor', 'AsNode']
        ours.TitledDetails == ['AsTitled', 'AsMagazine', 'AsNode']
    }

    def "a fragment on a union exposes the type-specific selection through fragments(), and the value can be cast to the member"() {
        when:
        def search = run('Search', ['x']).search()
        def book = search[0].fragments().searchDetails()
        def author = search[1].fragments().searchDetails()
        def magazine = search[2].fragments().searchDetails()
        def helper = loader.loadClass('com.example.Helper').getMethod('title', loader.loadClass('com.example.model.fragment.SearchDetails'))

        then:
        book.class.name == 'com.example.model.fragment.SearchDetails$AsBook'
        loader.loadClass('com.example.model.fragment.SearchDetails').isInstance(book)
        loader.loadClass('com.example.model.fragment.SearchDetails$AsBook').cast(book).title() == 'Dune'
        book.__typename() == 'Book'

        and: 'the other types are read as the record of the abstract type'
        author.class.name == 'com.example.model.fragment.SearchDetails$AsSearchResult'
        author.__typename() == 'Author'
        magazine.class.name == 'com.example.model.fragment.SearchDetails$AsSearchResult'

        and: 'a caller reaches the member with a pattern'
        helper.invoke(null, book) == 'Dune'
        helper.invoke(null, author) == 'none (Author)'
    }

    def "a fragment on an interface declares the common fields on the sealed type and reads the type-specific ones from the member"() {
        when:
        def book = run('FindNode', ['b']).node().fragments().nodeDetails()
        def author = run('FindNode', ['a']).node().fragments().nodeDetails()
        def magazine = run('FindNode', ['m']).node().fragments().nodeDetails()
        def helper = loader.loadClass('com.example.Helper').getMethod('describe', loader.loadClass('com.example.model.fragment.NodeDetails'))

        then:
        book.id() == 'b'
        book.class.name == 'com.example.model.fragment.NodeDetails$AsBook'
        book.title() == 'Dune'
        book.author().class.name == 'com.example.model.fragment.NodeDetails$Author'
        book.author().name() == 'Herbert'
        author.class.name == 'com.example.model.fragment.NodeDetails$AsAuthor'
        author.name() == 'Herbert'
        magazine.class.name == 'com.example.model.fragment.NodeDetails$AsNode'
        magazine.id() == 'm'
        helper.invoke(null, book) == 'b Dune by Herbert'
        helper.invoke(null, author) == 'a Herbert'
        helper.invoke(null, magazine) == 'm'

        and: 'a fragment without a type-specific selection stays a record, spread beside it'
        run('FindNode', ['b']).node().fragments().nodeId().id() == 'b'
        run('FindNode', ['b']).node().fragments().nodeId().class.name == 'com.example.model.fragment.NodeId'
    }

    def "a condition on an interface is a member that reads the object types that it names, and an object type of its own condition is read as that one"() {
        when:
        def book = run('FindTitled', ['b']).node().fragments().titledDetails()
        def magazine = run('FindTitled', ['m']).node().fragments().titledDetails()
        def author = run('FindTitled', ['a']).node().fragments().titledDetails()

        then:
        book.class.name == 'com.example.model.fragment.TitledDetails$AsTitled'
        book.title() == 'Dune'
        magazine.class.name == 'com.example.model.fragment.TitledDetails$AsMagazine'
        magazine.title() == 'Wired'
        magazine.issue() == 7
        author.class.name == 'com.example.model.fragment.TitledDetails$AsNode'
    }

    def "a member that spreads a fragment has a holder, and it is read from the same object"() {
        when:
        def book = run('FindSpread', ['b']).node().fragments().withSpread()
        def author = run('FindSpread', ['a']).node().fragments().withSpread()

        then:
        book.class.name == 'com.example.model.fragment.WithSpread$AsBook'
        book.id() == 'b'
        book.fragments().bookBits().pages() == 412
        author.class.name == 'com.example.model.fragment.WithSpread$AsNode'
        author.id() == 'a'
    }

    def "an abstract selection below a fragment keeps its nested sealed interface"() {
        when:
        def featured = run('GetLibrary', []).library().fragments().libraryParts().featured()

        then:
        featured.class.name == 'com.example.model.fragment.LibraryParts$AsBook'
        featured.pages() == 412
    }

    def "two fragments on an abstract type with one capitalised name in one package are a name collision that names both fragments"() {
        when:
        def result = generateCase('''
            fragment found on SearchResult { ... on Book { title } }
            fragment Found on SearchResult { ... on Author { name } }
            query Twice($text: String!) { search(text: $text) { ...found ...Found } }
        ''')
        def errors = result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR && it.code() == Diagnostic.NAME_COLLISION }

        then:
        errors.any { it.message().contains('com.example.model.Found:') && it.message().contains("fragment 'found'") && it.message().contains("fragment 'Found'") }
    }

    def "a fragment on an abstract type named like the decoder of its sealed interface generates and compiles"() {
        when:
        def result = generateCase('''
            fragment Reader on SearchResult { ... on Titled { title } ... on Author { name } }
            query Find($text: String!) { search(text: $text) { ...Reader } }
        ''')

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragment-abstract-reader'), result.files()).success
    }

    def "a member of a condition on an interface keeps the selections of the fragment's own type, spread through another fragment too"() {
        when:
        def result = generateCase('''
            fragment NodeBits on Node { id }
            fragment Details on Node { ...NodeBits ... on Titled { title } }
            query Find($id: ID!) { node(id: $id) { ...Details } }
        ''')
        def source = result.files().find { it.path() == 'com/example/model/Details.java' }.content()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        source.contains('record AsTitled(')
        source =~ /(?s)record AsTitled\([^)]*String id/
        ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragment-abstract-root'), result.files()).success
    }

    def "the default style makes the interface of a fragment on an abstract type as before"() {
        when:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').build())
                .withSchemaDirectory(FIXTURE).build().generate()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        !result.files().any { it.content().contains('sealed interface SearchDetails') }
    }

    private Map<String, List<String>> nested(String pattern) {
        files.findAll { it.path().contains(pattern) || it.path().endsWith(pattern) }.findAll { !it.path().endsWith('package-info.java') }.collectEntries {
            [(it.path().substring(it.path().lastIndexOf('/') + 1) - '.java'): (it.content() =~ /(?m)^    (?:public |static |final |sealed |abstract )*(?:record|interface|class) (\w+)/).collect { it[1] }.findAll { !SHAPES.contains(it) }]
        }
    }

    private static List<GeneratedFile> generate(Path directory) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY)
                        .clientPackageLayout(ClientPackageLayout.SPLIT).generateInterface(true).clientId('stub').clientSchema('models').build())
                .withSchemaDirectory(directory).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.WARNING }.isEmpty()
        result.files()
    }

    private static GenerationResult generateCase(String operations) {
        Path work = Files.createTempDirectory('legacy-fragment-abstract-cases')
        Files.writeString(work.resolve('schema.graphqls'), Files.readString(FIXTURE.resolve('schema.graphqls')))
        Files.writeString(Files.createDirectories(work.resolve('ops')).resolve('case.graphql'), operations)
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY).build())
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
