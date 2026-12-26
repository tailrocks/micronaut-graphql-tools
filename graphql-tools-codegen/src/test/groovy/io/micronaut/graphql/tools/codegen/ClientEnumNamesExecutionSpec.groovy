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
 * Enum values that are Java keywords, or the name of a member that the generated enum has itself, are read and written by
 * a running client under their schema names, in both client styles.
 */
class ClientEnumNamesExecutionSpec extends Specification {

    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientEnumNamesExecutionSpec.getResource('/schema/client-enum-names').toURI())

    // the constant of each value of the schema
    static final Map<String, String> CONSTANTS = [public: 'public_', private: 'private__', 'private_': 'private_', class: 'class_',
                                                  '_': '__', rawValue: 'rawValue', PUBLIC: 'PUBLIC',
                                                  type: 'type', context: 'context', decoder: 'decoder']

    // "public_" and "class_" are no values of the schema, although constants have these names
    static final String STUB = '''
        package com.example;

        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;

        @Controller("/graphql")
        public class Stub {
            public static volatile String received;

            @Post(produces = "application/json")
            public String post(@Body String body) {
                received = body;
                return "{\\"data\\":{\\"echo\\":[\\"public\\",\\"private\\",\\"private_\\",\\"class\\",\\"_\\",\\"rawValue\\",\\"PUBLIC\\",\\"type\\",\\"context\\",\\"decoder\\","
                        + "\\"public_\\",\\"class_\\"]}}";
            }
        }
    '''

    static final String HOLDER = ClientStyleExecutionSpec.HOLDER

    def "a client of style #style reads and writes every value under its schema name"() {
        given:
        def options = Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style)
                .generateInterface(true).clientId('stub').clientSchema('models').build()
        def generated = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(FIXTURE).build().generate()
        assert generated.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        def compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-enum-names'), generated.files(),
                ['com/example/Stub.java': STUB, 'com/example/Holder.java': HOLDER], FIXTURE)
        assert compiled.success: compiled.toString()
        def loader = compiled.isolated('codegen.client.server.classpath')
        def previous = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def server = loader.loadClass('io.micronaut.context.ApplicationContext')
                .run(loader.loadClass('io.micronaut.runtime.server.EmbeddedServer'), ['micronaut.server.port': -1])
        def context = server.applicationContext
        context.environment.addPropertySource(loader.loadClass('io.micronaut.context.env.PropertySource')
                .of(['micronaut.http.services.stub.url': "http://localhost:${server.port}".toString()]))
        def word = loader.loadClass('com.example.model.Word')
        def constant = { String name -> word.enumConstants.find { it.name() == name } }
        def all = CONSTANTS.values().collect { constant(it) }
        def filter = loader.loadClass('com.example.model.WordFilter').constructors.find { it.parameterCount == 1 }
                .newInstance(constant('class_'))

        when:
        def result = context.getBean(loader.loadClass('com.example.Client')).echo(constant('public_'), filter, all)
        def read = result instanceof List ? result : result.echo()
        def sent = context.getBean(loader.loadClass('io.micronaut.json.JsonMapper'))
                .readValue(loader.loadClass('com.example.Stub').received as String, loader.loadClass('java.lang.Object'))

        then: 'what the client sends'
        sent.variables == [word: 'public', filter: [word: 'class'], words: CONSTANTS.keySet() as List]

        and: 'what it reads; a name of a constant that is not a value of the schema is an unknown value'
        read*.name() == CONSTANTS.values() as List + [unknown, unknown]
        style != ClientStyle.APOLLO_LEGACY || read.take(CONSTANTS.size())*.rawValue() == CONSTANTS.keySet() as List

        cleanup:
        context?.close()
        Thread.currentThread().contextClassLoader = previous

        where:
        style                       | unknown
        ClientStyle.DEFAULT         | 'UNKNOWN__'
        ClientStyle.APOLLO_LEGACY   | '$UNKNOWN'
    }
}
