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

import com.sun.net.httpserver.HttpServer
import graphql.ExecutionInput
import graphql.GraphQL
import graphql.language.FragmentDefinition
import graphql.parser.Parser
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.serde.ObjectMapper
import spock.lang.Specification
import spock.lang.TempDir

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

/**
 * The first letter of a generated top-level type name in the legacy client style (#1012): the legacy generator capitalises the SDL name of
 * a fragment, an operation, an input and an enum, and this generator writes the same simple names, and the same file names. The document
 * keeps the SDL spelling.
 */
class LegacyNameCaseSpec extends Specification {

    static final Path FIXTURE = Paths.get(LegacyNameCaseSpec.getResource('/schema/client-legacy-case').toURI())

    @TempDir Path dir

    def "a lowercase SDL name of a fragment, an operation, an input and an enum is a capitalised class, and the source compiles"() {
        when:
        def result = generate()
        def names = names(result)

        then:
        result.diagnostics().findAll { it.isError() || it.severity() == Diagnostic.Severity.WARNING }.isEmpty()
        names == ['BookDetails', 'BookFilter', 'BookParts', 'Genre', 'MIxedEnum', 'MIxedFragment', 'MIxedInput', 'MIxedOperationQuery',
                  'SelectedBookQuery', 'WithMixedQuery'] as Set
        result.files().any { it.path() == 'com/example/model/fragment/BookDetails.java' }
        new GoldenFiles().assertMatches('client-legacy-case', result.files())
        ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-case'), result.files()).success
    }

    def "the generated lowercase operation executes over HTTP against the original SDL"() {
        given:
        def compiled = ClientCompilation.checked(dir, generate().files(), [:], FIXTURE)
        assert compiled.success: compiled.toString()
        def loader = compiled.isolated()
        def serverMapper = ObjectMapper.getDefault()
        def thread = Thread.currentThread()
        def previous = thread.contextClassLoader
        thread.contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').run()
        def mapper = context.getBean(loader.loadClass('io.micronaut.serde.ObjectMapper'))
        def genre = loader.loadClass('com.example.model.type.Genre').POETRY
        def filter = loader.loadClass('com.example.model.type.BookFilter').builder().title('The Raven').build()
        def request = loader.loadClass('com.example.model.SelectedBookQuery').builder().filter(filter).genre(genre).build()

        def wiring = RuntimeWiring.newRuntimeWiring().type('Query', { type ->
            type.dataFetcher('book', { environment ->
                [title: environment.getArgument('filter').title, genre: environment.getArgument('genre')]
            })
        }).build()
        def sdl = new SchemaParser().parse(FIXTURE.resolve('schema.graphqls').toFile())
        def graphql = GraphQL.newGraphQL(new SchemaGenerator().makeExecutableSchema(sdl, wiring)).build()
        def received = new AtomicReference<Map>()
        def server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        server.createContext('/graphql', { exchange ->
            exchange.withCloseable {
                Map payload = serverMapper.readValue(exchange.requestBody, Map)
                received.set(payload)
                def executed = graphql.execute(ExecutionInput.newExecutionInput().query(payload.query).operationName(payload.operationName)
                        .variables(payload.variables).build())
                byte[] bytes = serverMapper.writeValueAsBytes(executed.toSpecification())
                exchange.sendResponseHeaders(200, bytes.length)
                exchange.responseBody.write(bytes)
            }
        })
        server.start()

        when:
        def post = HttpRequest.newBuilder(URI.create("http://127.0.0.1:${server.address.port}/graphql"))
                .timeout(Duration.ofSeconds(10))
                .header('Content-Type', 'application/json')
                .POST(HttpRequest.BodyPublishers.ofByteArray(request.encodeRequest(mapper))).build()
        def reply = HttpClient.newHttpClient().send(post, HttpResponse.BodyHandlers.ofByteArray())
        def result = request.decodeResponse(mapper, reply.body())
        def body = received.get()
        def document = new Parser().parseDocument(body.query)

        then:
        reply.statusCode() == 200
        body.operationName == 'selectedBook'
        document.definitions.findAll { it instanceof FragmentDefinition }*.name as Set == ['bookDetails', 'bookParts'] as Set
        result.errors().empty
        def details = result.dataOrThrow().book().fragments().bookDetails()
        details.title() == 'The Raven'
        details.fragments().bookParts().genre() == genre

        cleanup:
        server?.stop(0)
        context?.close()
        thread?.contextClassLoader = previous
        loader?.close()
    }

    def "fragments that differ only in the first letter are a name collision that names both"() {
        given:
        Path work = Files.createTempDirectory(dir, 'legacy-case-collision')
        Files.writeString(work.resolve('schema.graphqls'), 'type Query { book: Book } type Book { title: String! }')
        Files.writeString(work.resolve('ops.graphql'), 'fragment bookDetails on Book { title } fragment BookDetails on Book { title } query Q { book { ...bookDetails ...BookDetails } }')

        when:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options())
                .withSchemaDirectory(work).build().generate()
        def errors = result.diagnostics().findAll { it.code() == Diagnostic.NAME_COLLISION }

        then:
        errors.size() == 1
        errors[0].message().contains("fragment 'bookDetails'")
        errors[0].message().contains("fragment 'BookDetails'")
    }

    private static Options options() {
        Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY).clientPackageLayout(ClientPackageLayout.SPLIT).build()
    }

    private static def generate() {
        GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused')).withOptions(options())
                .withSchemaDirectory(FIXTURE).withOperationDirectory(FIXTURE.resolve('ops')).build().generate()
    }

    private static Set<String> names(def result) {
        result.files().findAll { it.path().endsWith('.java') && !it.path().endsWith('package-info.java') && it.path() != 'com/example/Client.java' }
                .collect { it.path().substring(it.path().lastIndexOf('/') + 1) - '.java' } as Set
    }
}
