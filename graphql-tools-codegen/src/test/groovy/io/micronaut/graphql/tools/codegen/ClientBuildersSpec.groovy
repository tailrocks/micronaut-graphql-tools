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

import io.micronaut.graphql.tools.codegen.golden.KotlinCompilerProcess
import io.micronaut.serde.ObjectMapper
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The builders of the style APOLLO_LEGACY: a request built with them and a record built with the constructor encode alike, the three
 * states of a position that may be left out are exact, a required position is checked by build(), and the builders work from Java,
 * Kotlin and Groovy and against a server that applies the default of an argument.
 */
class ClientBuildersSpec extends Specification {

    @TempDir Path dir
    @TempDir @Shared Path sharedDir

    static final Path FIXTURE = Paths.get(ClientBuildersSpec.getResource('/schema/client-legacy-builders').toURI())

    static final String STUB = '''
        package com.example;

        import graphql.ExecutionInput;
        import graphql.ExecutionResult;
        import graphql.GraphQL;
        import graphql.schema.idl.RuntimeWiring;
        import graphql.schema.idl.SchemaGenerator;
        import graphql.schema.idl.SchemaParser;
        import io.micronaut.http.annotation.Body;
        import io.micronaut.http.annotation.Controller;
        import io.micronaut.http.annotation.Post;
        import io.micronaut.serde.ObjectMapper;
        import java.util.HashMap;
        import java.util.LinkedHashMap;
        import java.util.Map;

        @Controller("/graphql")
        public class Stub {
            private static final String SDL = """
        @@SDL@@
        """;
            private final ObjectMapper mapper;
            private final GraphQL graphql;

            public Stub(ObjectMapper mapper) {
                this.mapper = mapper;
                RuntimeWiring wiring = RuntimeWiring.newRuntimeWiring()
                        .type("Query", type -> type
                                .dataFetcher("page", env -> new HashMap<>(env.getArguments()))
                                .dataFetcher("findBook", env -> Map.of("id", "1", "title", String.valueOf((Object) env.getArgument("input")))))
                        .build();
                this.graphql = GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(SDL), wiring)).build();
            }

            @Post(produces = "application/json")
            public String post(@Body String body) throws Exception {
                Map<?, ?> request = mapper.readValue(body, Map.class);
                Map<String, Object> variables = new LinkedHashMap<>();
                if (request.get("variables") instanceof Map<?, ?> given) {
                    given.forEach((key, value) -> variables.put((String) key, value));
                }
                ExecutionResult result = graphql.execute(ExecutionInput.newExecutionInput().query((String) request.get("query")).variables(variables).build());
                return mapper.writeValueAsString(result.toSpecification());
            }
        }
    '''

    @Shared List<GeneratedFile> legacy
    @Shared ClientCompilation.Result compiled
    @Shared ClientCompilation.Result served
    @Shared KotlinCompilation.Result kotlinCaller
    @Shared def context
    @Shared def serverLoader
    @Shared ClassLoader previous
    @Shared String url

    def setupSpec() {
        legacy = generate(options(ClientStyle.APOLLO_LEGACY))
        compiled = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-builders'), legacy, [
                'com/example/caller/BuilderJavaCaller.java': resource('BuilderJavaCaller.java')], FIXTURE)
        assert compiled.success: compiled.toString()
    }

    def cleanupSpec() {
        context?.close()
        if (previous != null) {
            Thread.currentThread().contextClassLoader = previous
        }
    }

    def "the default style has no builders"() {
        expect:
        generate(options(ClientStyle.DEFAULT)).every { !it.content().contains('Builder') && !it.content().contains('builder()') }
    }

    def "an input record with a field named builder gets no builder, and the output compiles"() {
        given:
        def work = Files.createTempDirectory(dir, 'client-builders-name')
        Files.writeString(work.resolve('schema.graphqls'), 'type Query { f(input: Options): Int }\ninput Options { builder: String }')
        Files.writeString(work.resolve('a.graphql'), 'query Q($input: Options) { f(input: $input) }')
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options(ClientStyle.APOLLO_LEGACY))
                .withSchemaDirectory(work).build().generate()

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        !result.files().find { it.path() == 'com/example/model/Options.java' }.content().contains('Builder')
        ClientCompilation.plain(Files.createTempDirectory(dir, 'client-builders-name-c'), result.files()).success
    }

    def "a request that the builders make has the same JSON as the one that the constructors make"() {
        given:
        def loader = compiled.isolated()

        when:
        def built = withMapper(loader) { mapper -> groovyRequest(loader, mapper) }
        def constructed = withMapper(loader) { mapper ->
            def input = loader.loadClass('com.example.model.LibraryFindBookInput').constructors[0].newInstance(genre(loader, 'SCIENCE'),
                    inputValue(loader).of(['a', 'b']), inputValue(loader).of(1999), inputValue(loader).omitted(), inputValue(loader).omitted(),
                    inputValue(loader).omitted())
            def variables = loader.loadClass('com.example.model.LibraryFindBookQuery$Variables').constructors[0].newInstance(input)
            new String(loader.loadClass('com.example.model.LibraryFindBookQuery').constructors[0].newInstance(variables).encodeRequest(mapper), 'UTF-8')
        }

        then:
        built == constructed
        json(built).variables == [input: [genre: 'SCIENCE', tags: ['a', 'b'], year: 1999]]
    }

    def "a Java, a Kotlin and a Groovy caller build the same request, and each sends null without a cast"() {
        given:
        def java = compiled.isolated()
        def kotlin = kotlinLoader(java)

        when:
        def fromJava = withMapper(java) { mapper ->
            java.loadClass('com.example.caller.BuilderJavaCaller').encode(mapper, genre(java, 'SCIENCE'), ['a', 'b'], 1999)
        }
        def fromKotlin = withMapper(kotlin) { mapper ->
            kotlin.loadClass('com.example.caller.BuilderKotlinCaller').encode(mapper, genre(kotlin, 'SCIENCE'), ['a', 'b'], 1999)
        }
        def fromGroovy = withMapper(java) { mapper -> groovyRequest(java, mapper) }

        then:
        fromJava == fromKotlin
        fromJava == fromGroovy

        and: 'null is an explicit null in each language'
        def expected = [input: [genre: 'FICTION', tags: null, year: null]]
        json(withMapper(java) { mapper -> java.loadClass('com.example.caller.BuilderJavaCaller').explicitNull(mapper, genre(java, 'FICTION')) }).variables == expected
        json(withMapper(kotlin) { mapper -> kotlin.loadClass('com.example.caller.BuilderKotlinCaller').explicitNull(mapper, genre(kotlin, 'FICTION')) }).variables == expected
        json(withMapper(java) { mapper ->
            newRequest(java, mapper, input(java) { it.genre(genre(java, 'FICTION')).tags(null).year(null) })
        }).variables == expected
    }

    def "the Input setters send the three states, from Java and Kotlin"() {
        given:
        def java = compiled.isolated()
        def kotlin = kotlinLoader(java)

        expect:
        json(states(java, 'java', inputValue(java).omitted(), inputValue(java).omitted())).variables.input == [genre: 'FICTION']
        json(states(java, 'java', inputValue(java).nullValue(), inputValue(java).nullValue())).variables.input == [genre: 'FICTION', year: null, tags: null]
        json(states(java, 'java', inputValue(java).of(5), inputValue(java).of(['x']))).variables.input == [genre: 'FICTION', year: 5, tags: ['x']]
        json(states(kotlin, 'kotlin', inputValue(kotlin).omitted(), inputValue(kotlin).omitted())).variables.input == [genre: 'FICTION']
        json(states(kotlin, 'kotlin', inputValue(kotlin).nullValue(), inputValue(kotlin).nullValue())).variables.input == [genre: 'FICTION', year: null, tags: null]
        json(states(kotlin, 'kotlin', inputValue(kotlin).of(5), inputValue(kotlin).of(['x']))).variables.input == [genre: 'FICTION', year: 5, tags: ['x']]
    }

    def "Groovy callers send the three states with the Input setters, and Input(omitted) clears an earlier value"() {
        given:
        def loader = compiled.isolated()
        def value = inputValue(loader)

        expect:
        json(groovyStates(loader) { it.yearInput(value.omitted()) }).variables.input == [genre: 'FICTION']
        json(groovyStates(loader) { it.yearInput(value.nullValue()) }).variables.input == [genre: 'FICTION', year: null]
        json(groovyStates(loader) { it.yearInput(value.of(7)) }).variables.input == [genre: 'FICTION', year: 7]
        json(groovyStates(loader) { it.year(7).yearInput(value.omitted()) }).variables.input == [genre: 'FICTION']
        json(groovyStates(loader) { it.year(7).year(null) }).variables.input == [genre: 'FICTION', year: null]
    }

    def "the IfNotNull setters change nothing for a null and send any other value, while the plain setters keep sending null"() {
        given:
        def loader = compiled.isolated()

        expect:
        json(groovyStates(loader) { it.yearIfNotNull(null) }).variables.input == [genre: 'FICTION']
        json(groovyStates(loader) { it.yearIfNotNull(7) }).variables.input == [genre: 'FICTION', year: 7]
        json(groovyStates(loader) { it.year(null) }).variables.input == [genre: 'FICTION', year: null]
        json(groovyStates(loader) { it.tagsIfNotNull(['x']).yearIfNotNull(null) }).variables.input == [genre: 'FICTION', tags: ['x']]
        json(groovyStates(loader) { it.tagsIfNotNull(null) }).variables.input == [genre: 'FICTION']

        and: 'a null IfNotNull changes nothing, so an earlier value, null or omitted stays'
        json(groovyStates(loader) { it.year(7).yearIfNotNull(null) }).variables.input == [genre: 'FICTION', year: 7]
        json(groovyStates(loader) { it.year(7).yearIfNotNull(8) }).variables.input == [genre: 'FICTION', year: 8]
        json(groovyStates(loader) { it.year(null).yearIfNotNull(null) }).variables.input == [genre: 'FICTION', year: null]
    }

    def "a position that may be left out has the IfNotNull setter and a required position has none"() {
        given:
        def builder = compiled.isolated().loadClass('com.example.model.LibraryFindBookInput$Builder')
        def names = builder.methods*.name as Set

        expect:
        names.containsAll(['year', 'yearInput', 'yearIfNotNull', 'tags', 'tagsInput', 'tagsIfNotNull'])
        !names.contains('genreIfNotNull')
    }

    def "the request class has the IfNotNull setter of a variable that may be left out"() {
        given:
        def loader = compiled.isolated()
        def page = loader.loadClass('com.example.model.LibraryPageQuery')

        expect:
        (page.getMethod('builder').invoke(null).class.methods*.name as Set).contains('sizeIfNotNull')
    }

    def "a position of a nested input and of a list of inputs is omitted, null or a value, from each language"() {
        given:
        def java = compiled.isolated()
        def kotlin = kotlinLoader(java)
        def expected = [genre: 'FICTION', range: [from: 1, to: null], ranges: [[from: 2, to: 3, note: 'n'], [from: 4, note: null]]]

        expect:
        json(withMapper(java) { java.loadClass('com.example.caller.BuilderJavaCaller').nested(it, genre(java, 'FICTION')) }).variables.input == expected
        json(withMapper(kotlin) { kotlin.loadClass('com.example.caller.BuilderKotlinCaller').nested(it, genre(kotlin, 'FICTION')) }).variables.input == expected
        json(groovyNested(java)).variables.input == expected
    }

    def "a required position that was not set, or was set to null, fails build() and names the field"() {
        given:
        def loader = compiled.isolated()
        def inputType = loader.loadClass('com.example.model.LibraryFindBookInput')
        def range = loader.loadClass('com.example.model.YearRange')
        def query = loader.loadClass('com.example.model.LibraryFindBookQuery')

        when:
        inputType.builder().year(1).build()

        then:
        def unset = thrown(IllegalStateException)
        unset.message.contains('LibraryFindBookInput.genre')

        when:
        inputType.builder().genre(null).build()

        then:
        def nulled = thrown(IllegalStateException)
        nulled.message.contains('LibraryFindBookInput.genre')

        when:
        range.builder().to(2).build()

        then:
        def e1 = thrown(IllegalStateException)
        e1.message.contains('YearRange.from')

        when:
        query.builder().build()

        then:
        def e2 = thrown(IllegalStateException)
        e2.message.contains('LibraryFindBookQuery.input')

        when:
        query.builder().input(null).build()

        then:
        def e3 = thrown(IllegalStateException)
        e3.message.contains('LibraryFindBookQuery.input')
    }

    def "a builder is reusable, and build() does not reset it"() {
        given:
        def loader = compiled.isolated()
        def builder = loader.loadClass('com.example.model.LibraryFindBookInput').builder().genre(genre(loader, 'FICTION'))

        expect:
        builder.build() == builder.build()
        builder.year(3).build() != builder.yearInput(inputValue(loader).omitted()).build()
        builder.year(3).build() == builder.build()
    }

    def "against a server that applies the default of an argument, a builder that never sets it gets the default and one that sets null does not"() {
        given:
        def (loader, mapper) = server()
        def page = loader.loadClass('com.example.model.LibraryPageQuery')

        when:
        def unset = send(loader, mapper, page.builder().build())
        def explicit = send(loader, mapper, page.builder().size(null).build())
        def value = send(loader, mapper, page.builder().size(7).build())
        def omitted = send(loader, mapper, page.builder().size(7).sizeInput(inputValue(loader).omitted()).build())

        then:
        unset.page().size() == 3
        explicit.page().size() == null
        value.page().size() == 7
        omitted.page().size() == 3
    }

    def "against the same server, an input field with a default behaves the same way"() {
        given:
        def (loader, mapper) = server()
        def find = loader.loadClass('com.example.model.LibraryFindBookQuery')
        def inputType = loader.loadClass('com.example.model.LibraryFindBookInput')

        when:
        def unset = send(loader, mapper, find.builder().input(inputType.builder().genre(genre(loader, 'FICTION')).build()).build())
        def explicit = send(loader, mapper, find.builder().input(inputType.builder().genre(genre(loader, 'FICTION')).label(null).build()).build())

        then:
        unset.findBook().title().contains('label=none')
        explicit.findBook().title().contains('label=null')
    }

    // ----- helpers

    // the Kotlin caller is compiled once for the whole spec: its sources and the Java classes it compiles against never change
    private ClassLoader kotlinLoader(ClassLoader java) {
        if (kotlinCaller == null) {
            def result = KotlinCompilation.compile(Files.createTempDirectory(sharedDir, 'client-builders-kotlin'),
                    ['BuilderKotlinCaller.kt': resource('BuilderKotlinCaller.kt')], compiled.classes)
            assert result.success, result.output
            kotlinCaller = result
        }
        def stdlib = KotlinCompilerProcess.standardLibraryUrls()
        new URLClassLoader(([kotlinCaller.classes.toUri().toURL()] + stdlib) as URL[], java)
    }

    private groovyRequest(ClassLoader loader, mapper) {
        def input = input(loader) { it.genre(genre(loader, 'SCIENCE')).tags(['a', 'b']).year(1999) }
        newRequest(loader, mapper, input)
    }

    private String groovyStates(ClassLoader loader, Closure configure) {
        withMapper(loader) { mapper ->
            newRequest(loader, mapper, input(loader) { configure(it.genre(genre(loader, 'FICTION'))) })
        }
    }

    private String groovyNested(ClassLoader loader) {
        withMapper(loader) { mapper ->
            def range = loader.loadClass('com.example.model.YearRange')
            newRequest(loader, mapper, input(loader) {
                it.genre(genre(loader, 'FICTION')).range(range.builder().from(1).to(null).build())
                        .ranges([range.builder().from(2).to(3).note('n').build(), range.builder().from(4).note(null).build()])
            })
        }
    }

    private static String states(ClassLoader loader, String language, Object year, Object tags) {
        def caller = loader.loadClass("com.example.caller.Builder${language == 'java' ? 'Java' : 'Kotlin'}Caller")
        withMapper(loader) { mapper -> caller.states(mapper, genre(loader, 'FICTION'), year, tags) }
    }

    private static Object input(ClassLoader loader, Closure configure) {
        configure(loader.loadClass('com.example.model.LibraryFindBookInput').builder()).build()
    }

    private static String newRequest(ClassLoader loader, mapper, input) {
        def request = loader.loadClass('com.example.model.LibraryFindBookQuery').builder().input(input).build()
        new String(request.encodeRequest(mapper), 'UTF-8')
    }

    private static Object genre(ClassLoader loader, String name) {
        loader.loadClass('com.example.model.Genre')."$name"
    }

    private static Class inputValue(ClassLoader loader) {
        loader.loadClass('io.micronaut.graphql.tools.client.InputValue')
    }

    private static Map json(String text) {
        ObjectMapper.getDefault().readValue(text, Map)
    }

    private server() {
        if (context == null) {
            def sdl = new File(FIXTURE.toFile(), 'schema.graphqls').text
            served = ClientCompilation.checked(Files.createTempDirectory(sharedDir, 'client-builders-run'), legacy, [
                    'com/example/Stub.java': STUB.replace('@@SDL@@', sdl)], FIXTURE)
            assert served.success: served.toString()
            serverLoader = served.isolated('codegen.client.server.classpath')
            previous = Thread.currentThread().contextClassLoader
            Thread.currentThread().contextClassLoader = serverLoader
            def application = serverLoader.loadClass('io.micronaut.context.ApplicationContext')
            def server = application.run(serverLoader.loadClass('io.micronaut.runtime.server.EmbeddedServer'), ['micronaut.server.port': -1])
            url = "http://localhost:${server.port}/graphql".toString()
            context = server.applicationContext
        }
        [serverLoader, context.getBean(serverLoader.loadClass('io.micronaut.serde.ObjectMapper'))]
    }

    private Object send(ClassLoader loader, mapper, request) {
        def connection = new URL(url).openConnection()
        connection.doOutput = true
        connection.setRequestProperty('Content-Type', 'application/json')
        connection.outputStream.withCloseable { it.write(request.encodeRequest(mapper)) }
        request.decodeResponse(mapper, connection.inputStream.text).dataOrThrow()
    }

    private static <T> T withMapper(ClassLoader loader, Closure<T> action) {
        def contextLoader = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').builder().classLoader(loader).start()
        try {
            action.call(context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper')))
        } finally {
            context.close()
            Thread.currentThread().contextClassLoader = contextLoader
        }
    }

    private static Options options(ClientStyle style) {
        Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(style).build()
    }

    private static List<GeneratedFile> generate(Options options) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options)
                .withSchemaDirectory(FIXTURE).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }

    private static String resource(String name) {
        ClientBuildersSpec.getResourceAsStream("/client-builder-callers/${name}").text
    }
}
