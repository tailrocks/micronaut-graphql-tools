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
 * The result types of the legacy client style: the nested layout of a payload with a union and an interface, and the records that an
 * embedded server's replies decode into, read through accessors and through instanceof on the nested As types.
 */
class LegacyResultTypesSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(LegacyResultTypesSpec.getResource('/schema/client-legacy-results').toURI())

    static final String STUB = '''
        package com.example;

        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;

        @Controller("/graphql")
        public class Stub {
            private static String error(String typename, String fields) {
                return "{\\"data\\":{\\"__typename\\":\\"Mutation\\",\\"createBook\\":{\\"__typename\\":\\"CreateBookPayload\\",\\"data\\":null,\\"error\\":{\\"__typename\\":\\"" + typename + "\\"" + fields + "}}}}";
            }

            @Post(produces = "application/json")
            public String post(@Body String body) {
                if (body.contains("\\"operationName\\":\\"LibraryCreateBook\\"")) {
                    if (body.contains("\\"title\\":\\"bad\\"")) {
                        return error("ValidationError", ",\\"validationErrorCode\\":\\"TOO_LONG\\",\\"message\\":\\"invalid\\",\\"fields\\":[{\\"__typename\\":\\"FieldError\\",\\"field\\":\\"title\\",\\"message\\":\\"too long\\"}]");
                    }
                    if (body.contains("\\"title\\":\\"gone\\"")) {
                        return error("BookNotFound", ",\\"message\\":\\"gone\\",\\"id\\":\\"7\\"");
                    }
                    if (body.contains("\\"title\\":\\"clash\\"")) {
                        return error("Conflict", "");
                    }
                    if (body.contains("\\"title\\":\\"weird\\"")) {
                        return error("Surprise", "");
                    }
                    String genre = body.contains("\\"title\\":\\"poem\\"") ? "POETRY" : "SCIENCE";
                    return "{\\"data\\":{\\"__typename\\":\\"Mutation\\",\\"createBook\\":{\\"__typename\\":\\"CreateBookPayload\\",\\"data\\":{\\"__typename\\":\\"Book\\",\\"id\\":\\"9\\",\\"title\\":\\"New\\",\\"genre\\":\\"" + genre + "\\",\\"subtitle\\":null},\\"error\\":null}}}";
                }
                if (body.contains("\\"id\\":\\"b1\\"")) {
                    return "{\\"data\\":{\\"__typename\\":\\"Query\\",\\"node\\":{\\"__typename\\":\\"Book\\",\\"id\\":\\"b1\\",\\"title\\":\\"Dune\\",\\"genre\\":\\"FICTION\\"}}}";
                }
                if (body.contains("\\"id\\":\\"a1\\"")) {
                    return "{\\"data\\":{\\"__typename\\":\\"Query\\",\\"node\\":{\\"__typename\\":\\"Author\\",\\"id\\":\\"a1\\",\\"name\\":\\"Herbert\\"}}}";
                }
                if (body.contains("\\"id\\":\\"m1\\"")) {
                    return "{\\"data\\":{\\"__typename\\":\\"Query\\",\\"node\\":{\\"__typename\\":\\"Magazine\\",\\"id\\":\\"m1\\"}}}";
                }
                if (body.contains("\\"operationName\\":\\"LibraryBooks\\"")) {
                    return "{\\"data\\":{\\"__typename\\":\\"Query\\",\\"books\\":[{\\"__typename\\":\\"Book\\",\\"title\\":\\"A\\",\\"genre\\":\\"FICTION\\"},{\\"__typename\\":\\"Book\\",\\"title\\":\\"B\\",\\"genre\\":\\"POETRY\\"}]}}";
                }
                return "{\\"data\\":{\\"node\\":null},\\"errors\\":[{\\"message\\":\\"boom\\"}]}";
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
        files = generated.files()
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'legacy-results'), files, ['com/example/Stub.java': STUB,
                'com/example/Holder.java': HOLDER,
                'com/example/caller/LegacyCaller.java': LegacyResultTypesSpec.getResourceAsStream('/client-legacy-callers/LegacyCaller.java').text],
                FIXTURE)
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

    def "the golden snapshot of the legacy result types of a payload with a union and an interface"() {
        expect:
        new GoldenFiles().assertMatches('client-legacy-results', files)
    }

    def "the payload is a nested record with data and error, and error is a sealed interface of the As members and the rest"() {
        when:
        def source = files.find { it.path() == 'com/example/model/LibraryCreateBookMutation.java' }.content()

        then:
        source.contains('record Data(')
        source.find(/(?s)record Data\(\s+String __typename,\s+CreateBook createBook\s+\)/)
        source.find(/(?s)record CreateBook\(\s+String __typename,\s+@Nullable Data1 data,\s+@Nullable Error error\s+\)/)
        source.contains('sealed interface Error permits AsValidationError, AsBookNotFound, AsBookError')
        source.find(/(?s)record AsValidationError\(\s+String __typename,\s+ValidationErrorCode validationErrorCode,\s+String message,\s+List<Field> fields\s+\) implements Error/)
        source.find(/(?s)record Field\(\s+String __typename,\s+String field,\s+String message\s+\)/)
        source.find(/(?s)record AsBookNotFound\(\s+String __typename,\s+String message,\s+String id\s+\) implements Error/)
        source.find(/(?s)record AsBookError\(\s+String __typename\s+\) implements Error/)
    }

    def "the nested type names of each operation are the names of the legacy generator"() {
        expect:
        nested('LibraryCreateBookMutation') == ['AsBookError', 'AsBookNotFound', 'AsValidationError', 'Builder', 'CreateBook', 'Data', 'Data1', 'Error', 'Field', 'Variables']
        nested('LibraryNodeQuery') == ['AsAuthor', 'AsBook', 'AsNode', 'Builder', 'Data', 'Node', 'Variables']
        nested('LibraryBooksQuery') == ['Book', 'Builder', 'Data', 'Variables']
    }

    def "the instanceof test of a union member reads the record of the member, and its nested list of records"() {
        given:
        def data = create('bad')

        expect:
        caller().describe(data) == 'invalid TOO_LONG invalid title=too long'
        data.createBook().error().class.name == 'com.example.model.LibraryCreateBookMutation$AsValidationError'
        data.createBook().error().__typename() == 'ValidationError'
        data.createBook().__typename() == 'CreateBookPayload'
        data.__typename() == 'Mutation'
    }

    def "another member is its own record, a member the selection does not name and a type the client does not know are the As record of the union"() {
        expect:
        caller().describe(create('gone')) == 'missing 7'
        caller().describe(create('clash')) == 'other Conflict'
        create('clash').createBook().error().class.name == 'com.example.model.LibraryCreateBookMutation$AsBookError'
        caller().describe(create('weird')) == 'other Surprise'
        create('weird').createBook().error().class.name == 'com.example.model.LibraryCreateBookMutation$AsBookError'
    }

    def "an interface member is tested through instanceof, and another type is the As record of the interface with its typename"() {
        expect:
        caller().node(node('b1')) == 'book Dune b1'
        caller().node(node('a1')) == 'author Herbert'
        caller().node(node('m1')) == 'node m1 Magazine'
        node('b1').node().__typename() == 'Book'
    }

    def "a known enum value is its constant, an unknown one is the constant \$UNKNOWN, and the raw value is the schema's"() {
        given:
        def known = create('fine')
        def unknown = create('poem')
        def genre = loader.loadClass('com.example.model.Genre')

        expect:
        known.createBook().data().genre().name() == 'SCIENCE'
        known.createBook().data().genre().rawValue() == 'SCIENCE'
        known.createBook().data().subtitle() == null
        known.createBook().data().__typename() == 'Book'
        unknown.createBook().data().genre().name() == '$UNKNOWN'
        unknown.createBook().data().genre() == genre.valueOf('$UNKNOWN')
        caller().genre('FICTION').name() == 'FICTION'
        caller().genre('POETRY').name() == '$UNKNOWN'
        genre.safeValueOf(null).name() == '$UNKNOWN'
    }

    def "an enum value in a list is read the same way"() {
        when:
        def books = response('com.example.model.LibraryBooksQuery', 'com.example.model.LibraryBooksQuery$Variables',
                [loader.loadClass('io.micronaut.graphql.tools.client.InputValue').omitted()]).data().books()

        then:
        books*.genre()*.name() == ['FICTION', '$UNKNOWN']
        books*.title() == ['A', 'B']
    }

    def "a reply with data that is null and errors decodes into the data record with null components and the errors list"() {
        when:
        def response = response('com.example.model.LibraryNodeQuery', 'com.example.model.LibraryNodeQuery$Variables', ['missing'])

        then:
        response.data().node() == null
        response.errors()*.message() == ['boom']
        response.getErrors()*.message() == ['boom']
    }

    def "the generated interface returns the data record"() {
        given:
        def client = context.getBean(loader.loadClass('com.example.Client'))

        expect:
        caller().node(client.libraryNode('a1')) == 'author Herbert'
    }

    private Class caller() {
        loader.loadClass('com.example.caller.LegacyCaller')
    }

    private List<String> nested(String request) {
        loader.loadClass("com.example.model.$request").declaredClasses*.simpleName.sort()
    }

    private response(String request, String variables, List arguments) {
        def http = context.getBean(loader.loadClass('com.example.Holder')).http
        def values = loader.loadClass(variables).getConstructors()[0].newInstance(arguments as Object[])
        http.executeBlocking(loader.loadClass(request).getConstructors()[0].newInstance(values))
    }

    private create(String title) {
        def genre = loader.loadClass('com.example.model.Genre').FICTION
        def input = loader.loadClass('com.example.model.BookInput').getConstructors()[0].newInstance(title, genre)
        response('com.example.model.LibraryCreateBookMutation', 'com.example.model.LibraryCreateBookMutation$Variables', [input]).data()
    }

    private node(String id) {
        response('com.example.model.LibraryNodeQuery', 'com.example.model.LibraryNodeQuery$Variables', [id]).data()
    }
}
