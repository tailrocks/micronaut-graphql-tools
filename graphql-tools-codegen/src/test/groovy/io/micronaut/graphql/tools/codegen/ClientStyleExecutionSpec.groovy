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

import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * A client in the style APOLLO_LEGACY runs through GraphQLHttpClient against an embedded server: the response holds the Data record,
 * with one accessor for each root field, and the same call works through the generated interface.
 */
class ClientStyleExecutionSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientStyleExecutionSpec.getResource('/schema/client-legacy').toURI())

    static final String STUB = '''
        package com.example;

        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;

        @Controller("/graphql")
        public class Stub {
            @Post(produces = "application/json")
            public String post(@Body String body) {
                if (body.contains("\\"operationName\\":\\"LibraryCreateBook\\"")) {
                    return "{\\"data\\":{\\"createBook\\":{\\"id\\":\\"9\\",\\"title\\":\\"New\\",\\"genre\\":\\"SCIENCE\\"}}}";
                }
                if (body.contains("\\"id\\":\\"missing\\"")) {
                    return "{\\"data\\":{\\"book\\":null},\\"errors\\":[{\\"message\\":\\"not found\\"}]}";
                }
                return "{\\"data\\":{\\"book\\":{\\"id\\":\\"1\\",\\"title\\":\\"Dune\\",\\"author\\":{\\"name\\":\\"Herbert\\"}}}}";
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
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-style-run'), generated.files(),
                ['com/example/Stub.java': STUB, 'com/example/Holder.java': HOLDER], FIXTURE)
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

    def "GraphQLHttpClient returns the data record, and its accessor for the root field is the decoded value"() {
        given:
        def http = context.getBean(loader.loadClass('com.example.Holder')).http
        def variables = loader.loadClass('com.example.model.LibraryFindBookQuery$Variables').getConstructors()[0].newInstance('1')
        def request = loader.loadClass('com.example.model.LibraryFindBookQuery').getConstructors()[0].newInstance(variables)

        when:
        def response = http.executeBlocking(request)

        then:
        response.data().class.name == 'com.example.model.LibraryFindBookQuery$Data'
        response.data().book().title() == 'Dune'
        response.data().book().author().name() == 'Herbert'
        response.data.book().id() == '1'
        response.getErrors() == null
        response.errors().empty
    }

    def "a mutation reads its root field the same way, and a response with errors has them in the property"() {
        given:
        def http = context.getBean(loader.loadClass('com.example.Holder')).http
        def input = loader.loadClass('com.example.model.BookInput').getConstructors()[0]
                .newInstance('New', loader.loadClass('com.example.model.Genre').SCIENCE, '1')
        def create = loader.loadClass('com.example.model.LibraryCreateBookMutation')
        def variables = loader.loadClass('com.example.model.LibraryCreateBookMutation$Variables').getConstructors()[0].newInstance(input)
        def missingVariables = loader.loadClass('com.example.model.LibraryFindBookQuery$Variables').getConstructors()[0].newInstance('missing')
        def missing = loader.loadClass('com.example.model.LibraryFindBookQuery').getConstructors()[0].newInstance(missingVariables)

        when:
        def created = http.executeBlocking(create.getConstructors()[0].newInstance(variables))
        def failed = http.executeBlocking(missing)

        then:
        created.data().createBook().title() == 'New'
        created.data().createBook().genre().name() == 'SCIENCE'
        failed.data().book() == null
        failed.getErrors()*.message() == ['not found']
        failed.errors().size() == 1
    }

    def "the generated interface takes the variables and returns the data record"() {
        given:
        def client = context.getBean(loader.loadClass('com.example.Client'))

        expect:
        client.libraryFindBook('1').book().title() == 'Dune'
    }

    def "the descriptor has the data record as its result type and no root field"() {
        given:
        def variables = loader.loadClass('com.example.model.LibraryFindBookQuery$Variables').getConstructors()[0].newInstance('1')
        def request = loader.loadClass('com.example.model.LibraryFindBookQuery').getConstructors()[0].newInstance(variables)

        expect:
        request.getRootField() == null
        request.getResultType().type.name == 'com.example.model.LibraryFindBookQuery$Data'
    }
}
