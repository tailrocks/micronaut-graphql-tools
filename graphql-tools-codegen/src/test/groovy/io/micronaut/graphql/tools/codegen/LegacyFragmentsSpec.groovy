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
 * The fragments holder of the legacy client style: a record that spreads fragments has the component fragments, with one accessor for
 * each fragment, and the fragment records are read from the same JSON object as the record that holds them. The replies come from an
 * embedded server.
 */
class LegacyFragmentsSpec extends Specification {

    @TempDir Path dir
    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(LegacyFragmentsSpec.getResource('/schema/client-legacy-fragments').toURI())

    static final String STUB = '''
        package com.example;

        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;

        @Controller("/graphql")
        public class Stub {
            private static final String BOOK = "{\\"__typename\\":\\"Book\\",\\"id\\":\\"b1\\",\\"title\\":\\"Dune\\",\\"genre\\":\\"FICTION\\"";
            private static final String AUTHOR = "\\"author\\":{\\"__typename\\":\\"Author\\",\\"name\\":\\"Herbert\\"}";

            private static String data(String type, String field) {
                return "{\\"data\\":{\\"__typename\\":\\"" + type + "\\"," + field + "}}";
            }

            @Post(produces = "application/json")
            public String post(@Body String body) {
                if (body.contains("\\"operationName\\":\\"FragmentBookTwo\\"")) {
                    return data("Query", "\\"book\\":" + BOOK + "," + AUTHOR + "}");
                }
                if (body.contains("\\"operationName\\":\\"FragmentBook\\"")) {
                    return data("Query", "\\"book\\":" + BOOK + "}");
                }
                if (body.contains("\\"operationName\\":\\"FragmentShelf\\"")) {
                    return data("Query", "\\"shelf\\":{\\"__typename\\":\\"Shelf\\",\\"name\\":\\"Classics\\",\\"books\\":[" + BOOK + "},"
                            + "{\\"__typename\\":\\"Book\\",\\"title\\":\\"Emma\\",\\"genre\\":\\"FICTION\\"}],\\"featured\\":" + BOOK + "," + AUTHOR + "}}");
                }
                if (body.contains("\\"operationName\\":\\"FragmentSearch\\"")) {
                    return data("Query", "\\"search\\":[" + BOOK + "},{\\"__typename\\":\\"Author\\",\\"name\\":\\"Herbert\\"}]");
                }
                if (body.contains("\\"id\\":\\"a1\\"")) {
                    return data("Query", "\\"node\\":{\\"__typename\\":\\"Author\\",\\"id\\":\\"a1\\"}");
                }
                return data("Query", "\\"node\\":" + BOOK + "}");
            }
        }
    '''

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

    @Shared List<GeneratedFile> files
    @Shared ClientCompilation.Result compiled
    @Shared def context
    @Shared def loader
    @Shared ClassLoader previous

    def setupSpec() {
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY)
                .generateInterface(true).clientId('stub').clientSchema('models').build()
        def generated = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(FIXTURE).build().generate()
        assert generated.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        assert generated.diagnostics().findAll { it.severity() == Diagnostic.Severity.WARNING }.isEmpty()
        files = generated.files()
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'legacy-fragments'), files, ['com/example/Stub.java': STUB,
                'com/example/Holder.java': HOLDER], FIXTURE)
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

    def "the golden snapshot of the result types of selections that spread fragments"() {
        expect:
        new GoldenFiles().assertMatches('client-legacy-fragments', files)
    }

    def "the generated sources also compile against the documented class path of the generated client"() {
        when:
        def plain = ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-fragments-plain'), files)

        then:
        plain.success
        plain.errors.isEmpty()
    }

    def "a record with one fragment reads the fragment from the same object, and the plain accessors still work"() {
        when:
        def book = run('FragmentBook', ['b1']).book()

        then:
        book.id() == 'b1'
        book.title() == 'Dune'
        book.genre().name() == 'FICTION'
        book.fragments().bookTitle().title() == 'Dune'
        book.fragments().bookTitle().genre().name() == 'FICTION'
        book.fragments().bookTitle().class.name == 'com.example.model.BookTitle'
    }

    def "a record with two fragments has one accessor for each, and a fragment is a class that the record does not implement"() {
        when:
        def book = run('FragmentBookTwo', ['b1']).book()

        then:
        book.title() == 'Dune'
        book.fragments().bookTitle().title() == 'Dune'
        book.fragments().bookAuthor().author().name() == 'Herbert'
        book.author().name() == 'Herbert'
        !loader.loadClass('com.example.model.BookTitle').isInstance(book)
        loader.loadClass('com.example.model.BookTitle').isInstance(book.fragments().bookTitle())
        loader.loadClass('com.example.model.BookAuthor').isInstance(book.fragments().bookAuthor())
        loader.loadClass('com.example.model.BookTitle').isRecord()
    }

    def "a fragment that two selections of one operation spread is one class, and no nested type of the request class"() {
        when:
        def shelf = run('FragmentShelf', []).shelf()

        then:
        !nested('FragmentShelfQuery').contains('BookTitle')
        !nested('FragmentShelfQuery').contains('BookAuthor')
        shelf.books()*.fragments()*.bookTitle()*.title() == ['Dune', 'Emma']
        shelf.featured().fragments().bookTitle().title() == 'Dune'
        shelf.featured().fragments().bookAuthor().author().name() == 'Herbert'
        shelf.books()[0].fragments().bookTitle().class == shelf.featured().fragments().bookTitle().class
        shelf.books()[0].fragments().bookTitle().class.name == 'com.example.model.BookTitle'
        shelf.featured().fragments().class.name == 'com.example.model.FragmentShelfQuery$Featured$Fragments'
    }

    def "a fragment on a union member is read by the record of the member, which has its own holder"() {
        when:
        def found = run('FragmentSearch', ['x']).search()

        then:
        found[0].class.name == 'com.example.model.FragmentSearchQuery$AsBook'
        found[0].fragments().bookTitle().title() == 'Dune'
        found[1].class.name == 'com.example.model.FragmentSearchQuery$AsAuthor'
        found[1].fragments().authorName().name() == 'Herbert'
        found[1].name() == 'Herbert'
    }

    def "a fragment on an interface is read by the member that the selection names and by the record of the others"() {
        when:
        def book = run('FragmentNode', ['b1']).node()
        def author = run('FragmentNode', ['a1']).node()

        then:
        book.class.name == 'com.example.model.FragmentNodeQuery$AsBook'
        book.fragments().bookId().id() == 'b1'
        book.fragments().bookTitle().title() == 'Dune'
        author.class.name == 'com.example.model.FragmentNodeQuery$AsNode'
        author.fragments().bookId().id() == 'a1'
        author.__typename() == 'Author'
    }

    def "a record that has a holder is written without it"() {
        given:
        def mapper = context.getBean(loader.loadClass('io.micronaut.json.JsonMapper'))

        expect:
        mapper.writeValueAsString(run('FragmentBook', ['b1']).book()) == '{"__typename":"Book","id":"b1","title":"Dune","genre":"FICTION"}'
    }

    def "a record whose selection differs from the fragment still has the holder, and the style gives no warning"() {
        when:
        def result = generate('''
            fragment BookAuthor on Book { author { name } }
            query Differs($id: ID!) { book(id: $id) { author { id } ...BookAuthor } }
        ''')
        def source = result.files().find { it.path() == 'com/example/model/DiffersQuery.java' }.content()

        then:
        result.diagnostics().isEmpty()
        source.contains('Fragments fragments')
        !source.contains('record BookAuthor(')
        !source.contains('implements com.example')
    }

    def "a selection with the response key fragments, and a record named like a nested helper, are name collisions"() {
        when:
        def key = generate('''
            fragment BookTitle on Book { title }
            query Keyed($id: ID!) { book(id: $id) { fragments: id ...BookTitle } }
        ''')
        def helper = generate('''
            fragment BookTitle on Book { title }
            query Helper($id: ID!) { book(id: $id) { ...BookTitle } shelf { wire: featured { ...BookTitle } } }
        ''')

        then:
        key.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR && it.code() == Diagnostic.CLIENT_NAME_COLLISION }
        helper.diagnostics().any { it.severity() == Diagnostic.Severity.ERROR && it.code() == Diagnostic.CLIENT_NAME_COLLISION }
    }

    def "a fragment that is spread under skip or include is not in the holder, and a selection without fragments has none"() {
        when:
        def result = generate('''
            fragment BookTitle on Book { title }
            query Conditional($id: ID!, $with: Boolean!) { book(id: $id) { id ...BookTitle @include(if: $with) } shelf { name } }
        ''')
        def source = result.files().find { it.path() == 'com/example/model/ConditionalQuery.java' }.content()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        !source.contains('Fragments')
        !source.contains('Reader')
    }

    private static GenerationResult generate(String operations) {
        Path work = Files.createTempDirectory('legacy-fragments-cases')
        Files.writeString(work.resolve('schema.graphqls'), Files.readString(FIXTURE.resolve('schema.graphqls')))
        Files.writeString(Files.createDirectories(work.resolve('ops')).resolve('case.graphql'), operations)
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY).build())
                .withSchemaDirectory(work).build().generate()
    }

    private List<String> nested(String request) {
        loader.loadClass("com.example.model.$request").declaredClasses*.simpleName.sort()
    }

    private run(String name, List arguments) {
        def http = context.getBean(loader.loadClass('com.example.Holder')).http
        def request = "com.example.model.Fragment${name - 'Fragment'}Query".toString()
        def values = loader.loadClass(request + '$Variables').getConstructors()[0].newInstance(arguments as Object[])
        def constructor = loader.loadClass(request).getConstructors().find { it.parameterCount == 1 }
        http.executeBlocking(constructor.newInstance(values)).data()
    }
}
