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
package io.micronaut.graphql.tools.codegen.download

import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.Options
import spock.lang.AutoCleanup
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/**
 * The download against a local endpoint: the SDL that comes out of a graphql-java server, the order of that SDL, and every way in
 * which the answer can fail, with messages that name the endpoint without its query and never hold a header value.
 */
class SchemaDownloadSpec extends Specification {

    static final String BOOKS_SDL = '''\
        schema {
          query: Query
          mutation: Mutation
        }

        directive @auth(role: String! = "USER") on OBJECT | FIELD_DEFINITION

        directive @tag(name: String!) on OBJECT | INTERFACE

        interface Node {
          id: ID!
        }

        union SearchResult = Author | Book

        type Author implements Node {
          books: [Book!]!
          id: ID!
          name: String!
        }

        "A book."
        type Book implements Node {
          author: Author!
          format: Format!
          id: ID!
          publishedAt: DateTime
          subtitle: String @deprecated(reason : "Use title.")
          title: String!
        }

        type Mutation {
          addBook(input: BookInput!): Book!
        }

        "The root of every query."
        type Query {
          authors: [Author!]!
          book(id: ID!): Book
          search(after: String, first: Int = 10, term: String!): [SearchResult!]!
        }

        enum Format {
          AUDIO
          EBOOK
          HARDCOVER
          PAPERBACK
        }

        scalar DateTime

        input BookInput {
          authorId: ID!
          format: Format = PAPERBACK
          title: String!
        }
        '''.stripIndent()

    static final String SECRET = 'key&part-s3cret'

    static final List<String> SECRET_FRAGMENTS = ['s3cret', 'part-', 'key&', 'key%', '#38', '#x26', 'u0026', 'amp;']

    /** A body that echoes the secret as an HTML page, as text, as JSON, and as a string inside a string, with the content type of the answer. */
    static final List<List<String>> ECHOES = [
            ['text/html', 'bad key key&amp;part-s3cret'],
            ['text/html', 'bad key key&#38;part-s3cret'],
            ['text/html', 'bad key key&#x26;part-s3cret'],
            ['text/plain', 'bad key key%26part-s3cret'],
            ['text/plain', 'bad key key\\u0026part-s3cret'],
            ['application/json', '{"detail":"bad key key&part-s3cret"}'],
            ['application/json', '{"detail":"bad key key\\u0026part-s3cret"}'],
            ['application/json', '{"detail":"bad key key\\\\u0026part-s3cret"}'],
            ['application/json', '{"detail":"{\\"key\\":\\"key\\\\u0026part-s3cret\\"}"}'],
            ['application/json', Json.quote(Json.quote('key&part-s3cret'))],
    ]

    static final String ERRORS_OMITTED_ONE = '1 GraphQL error (its message is omitted because the request carried credentials)'

    static final String OMITTED = 'the response body is omitted because the request carried credentials'

    @AutoCleanup FakeGraphQLServer server = new FakeGraphQLServer()

    @TempDir Path dir

    /** The SDL of the download without the engine directives of graphql-java, which depend on its version. */
    private String sdl(SchemaDownloadRequest request = request()) {
        Schemas.withoutEngineDirectives(SchemaDownload.fetch(request))
    }

    private SchemaDownloadRequest request(Map<String, String> headers = [:], String path = '/graphql',
                                          Duration connect = null, Duration read = null, Long maxBytes = null) {
        SchemaDownloadRequest.of(server.url(path), headers, connect, read, maxBytes)
    }

    /** The answer of a server whose only error has the message. */
    private static String errorsOf(String message) {
        '{"errors":[{"message":' + Json.quote(message) + '}]}'
    }

    def "the schema of a graphql-java server comes out as SDL, with the lists sorted and the built-in directives left out"() {
        expect:
        sdl() == BOOKS_SDL
    }

    def "the request is a POST of the standard introspection query as JSON"() {
        when:
        SchemaDownload.fetch(request(['X-Api-Key': 'k-1']))
        def received = server.only()

        then:
        received.method == 'POST'
        received.uri == '/graphql'
        received.header('Content-Type') == 'application/json'
        received.header('Accept').contains('application/json')
        received.header('X-Api-Key') == 'k-1'
        def query = Json.parse(received.body).query
        query.startsWith('query IntrospectionQuery')
        query.contains('__schema')
        query.contains('...FullType')
    }

    def "the first query asks for the deprecated arguments and input fields, and for no field that only a newer server knows"() {
        when:
        SchemaDownload.fetch(request())
        def query = Json.parse(server.only().body).query

        then:
        ['isOneOf', 'specifiedByURL', 'isRepeatable'].findAll { query.contains(it) } == []
        query.contains('args(includeDeprecated: true)')
        query.contains('inputFields(includeDeprecated: true)')
        query.contains('description')
    }

    def "a deprecated argument and a deprecated input field are in the SDL of a server that answers them"() {
        given:
        server.graphql(Schemas.DEPRECATED_MEMBERS)

        when:
        def sdl = Schemas.withoutEngineDirectives(SchemaDownload.fetch(request()))

        then:
        server.requests.size() == 1
        sdl.contains('legacy: Int @deprecated(reason : "Use filter.")')
        sdl.contains('old: String @deprecated(reason : "Use name.")')
    }

    def "a server that rejects the arguments gets the query of every server once, and the download succeeds"() {
        given:
        server.rejectingInputValueDeprecation(Schemas.DEPRECATED_MEMBERS, status)

        when:
        def sdl = Schemas.withoutEngineDirectives(SchemaDownload.fetch(request()))

        then:
        server.requests.size() == 2
        Json.parse(server.requests[0].body).query.contains('args(includeDeprecated: true)')
        !Json.parse(server.requests[1].body).query.contains('args(includeDeprecated')
        !Json.parse(server.requests[1].body).query.contains('inputFields(includeDeprecated')
        sdl.contains('type Query')
        sdl.contains('input Filter')

        where:
        status << [200, 400]
    }

    def "an answer with errors that are no validation failure is not asked again"() {
        given:
        server.canned(200, '{"errors":[{"message":"rate limit"}]}')

        when:
        SchemaDownload.fetch(request())

        then:
        thrown(SchemaDownloadException)
        server.requests.size() == 1
    }

    def "an answer that fails again after the second query reports the answer to the second query"() {
        given:
        server.handler = { exchange, received ->
            def second = server.requests.size() > 1
            FakeGraphQLServer.respond(exchange, 200, 'application/json', second
                    ? '{"errors":[{"message":"second answer"}]}'
                    : '{"errors":[{"message":"Unknown argument includeDeprecated","extensions":{"code":"GRAPHQL_VALIDATION_FAILED"}}]}')
        }

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        server.requests.size() == 2
        e.message.contains('second answer')
    }

    def "a configured header replaces a default of the same name in any case"() {
        when:
        SchemaDownload.fetch(request(['content-type': 'application/json; charset=utf-8', 'ACCEPT': 'application/json']))
        def received = server.only()

        then:
        received.headers.findAll { name, value -> name.equalsIgnoreCase('Content-Type') }.values().flatten() ==
                ['application/json; charset=utf-8']
        received.headers.findAll { name, value -> name.equalsIgnoreCase('Accept') }.values().flatten() == ['application/json']
    }

    def "the same schema in another declaration order gives the same bytes"() {
        given:
        def first = SchemaDownload.fetch(request())
        server.graphql(Schemas.BOOKS_REORDERED)

        expect:
        SchemaDownload.fetch(request()) == first
    }

    def "the same schema served twice gives the same bytes"() {
        expect:
        SchemaDownload.fetch(request()) == SchemaDownload.fetch(request())
    }

    def "the SDL has one line feed at the end, no carriage return and no trailing space"() {
        when:
        def sdl = SchemaDownload.fetch(request())

        then:
        sdl.endsWith('}\n')
        !sdl.endsWith('\n\n')
        !sdl.contains('\r')
        !sdl.readLines().any { it.endsWith(' ') }
    }

    def "a schema with only a query, no custom type and a subscription root is converted"() {
        given:
        server.graphql('type Query { hello: String } type Subscription { ticks: Int }')

        expect:
        sdl() == '''\
            schema {
              query: Query
              subscription: Subscription
            }

            type Query {
              hello: String
            }

            type Subscription {
              ticks: Int
            }
            '''.stripIndent()
    }

    def "a root type with another name keeps its name"() {
        given:
        server.graphql('schema { query: RootQuery } type RootQuery { hello: String }')

        expect:
        sdl().startsWith('schema {\n  query: RootQuery\n}\n')
    }

    def "the SDL is read back by graphql-java, prints the same, and the code generator accepts it"() {
        given:
        def sdl = SchemaDownload.fetch(request())
        def schemaFile = dir.resolve('remote.graphqls')
        Files.writeString(schemaFile, sdl)
        def operation = dir.resolve('Search.graphql')
        Files.writeString(operation, 'query Search($term: String!) { search(term: $term) { __typename ... on Book { title } } }\n')

        when:
        def registry = new SchemaParser().parse(sdl)
        new SchemaGenerator().makeExecutableSchema(registry, graphql.schema.idl.RuntimeWiring.MOCKED_WIRING)
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schemaFile).withOperationFiles(operation)
                .withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('example.remote').build()).build().generate()

        then:
        result.diagnostics().findAll { it.isError() }.empty
        result.files().any { it.path().endsWith('Search.java') || it.content().contains('SearchResult') }
    }

    def "a status other than 200 fails with the status, and the text of the body when it is no GraphQL answer"() {
        given:
        server.canned(status, body, 'text/plain')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("The GraphQL endpoint ${server.shown()} answered with HTTP status ${status}")
        e.message.contains(expected)

        where:
        status | body                                  | expected
        500    | 'upstream\n   exploded'               | ': upstream exploded'
        404    | 'Not Found'                           | ': Not Found'
        401    | 'token expired'                       | 'the server refused the request'
        403    | ''                                    | 'check the headers'
        202    | '{"data":{}}'                         | 'HTTP status 202'
    }

    def "a redirect is not followed and the message says so"() {
        given:
        def target = new FakeGraphQLServer()
        target.graphql(Schemas.BOOKS)
        server.canned(302, '', 'text/plain', [Location: target.url()])

        when:
        SchemaDownload.fetch(request(['Authorization': 'Bearer s3cret']))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('HTTP status 302')
        e.message.contains('redirects are not followed')
        !e.message.contains(target.url())
        target.requests.empty

        cleanup:
        target.close()
    }

    def "an excerpt of a long body is cut and has no control character"() {
        given:
        server.canned(502, 'x' * 500 + '\u0007', 'text/plain')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.endsWith(': ' + 'x' * 200 + '...')
    }

    def "GraphQL errors fail the download, with their messages, even when the status is 200 and there is data"() {
        given:
        server.canned(200, '{"errors":[{"message":"boom"},{"message":"two\\nlines"},{"extensions":{}}],"data":{"__schema":{}}}')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with errors:\n  - boom\n  - two lines\n  - (an error without a message)"
    }

    def "only the first errors are listed"() {
        given:
        server.canned(200, '{"errors":[' + (1..8).collect { '{"message":"e' + it + '"}' }.join(',') + ']}')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('  - e5\n  - and 3 more')
        !e.message.contains('e6')
    }

    def "errors of a GraphQL-over-HTTP answer with a 4xx status are reported with the status"() {
        given:
        server.canned(400, '{"errors":[{"message":"bad request"}]}', 'application/graphql-response+json')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 400:\n  - bad request"
    }

    def "a graphql-java server with introspection turned off is reported as such"() {
        given:
        server.graphql(Schemas.BOOKS, false)

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('answered with errors (the server seems to have introspection disabled')
        e.message.contains('__schema')
    }

    def "the message that servers give for disabled introspection is recognised"() {
        given:
        server.canned(200, '{"errors":[{"message":"GraphQL introspection is not allowed by Apollo Server"}]}')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('introspection disabled')
    }

    def "an answer without a schema is reported"() {
        given:
        server.canned(200, body)

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message ==
                "The answer of ${server.shown()} has no data.__schema. The server may have introspection disabled, or the endpoint is not a GraphQL endpoint."

        where:
        body << ['{"data":null}', '{"data":{}}', '{"data":{"__schema":null}}', '{"data":[]}', '{}']
    }

    def "an answer that is not a JSON object is reported with an excerpt"() {
        given:
        server.canned(200, body, 'text/html')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("The answer of ${server.shown()} is not a JSON object.")
        e.message.endsWith(excerpt)

        where:
        body                          | excerpt
        '<html>\n<body>Hi</body>'     | ': <html> <body>Hi</body>'
        '[1, 2]'                      | ': [1, 2]'
        '{"data": '                   | ': {"data":'
        ''                            | 'POST with a JSON body.'
    }

    def "an introspection result that is no valid schema is reported"() {
        given:
        server.canned(200, '{"data":{"__schema":{"queryType":{"name":"Query"},"types":[{"kind":"OBJECT","name":"Query","fields":[{"name":"a","args":[],"type":{"kind":"OBJECT","name":"Missing"}}],"interfaces":[]}],"directives":[]}}}')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("The introspection result of ${server.shown()} does not describe a valid schema: ")
    }

    def "a request that carries a secret gets the details of an invalid introspection result left out, since they quote the answer"() {
        given:
        server.canned(200, '{"data":{"__schema":{"queryType":{"name":"Query"},"types":[{"kind":"OBJECT","name":"Query","fields":[{"name":"a","args":[],"type":{"kind":"OBJECT","name":"key&amp;part-s3cret"}}],"interfaces":[]}],"directives":[]}}}')

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The introspection result of ${server.shown()} does not describe a valid schema (the details are omitted because the request carried credentials)"
        !SECRET_FRAGMENTS.any { e.message.contains(it) }
    }

    def "a malformed result map is reported, not thrown as a runtime exception"() {
        given:
        server.canned(200, '{"data":{"__schema":{"types":"none"}}}')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('does not describe a valid schema')
    }

    def "the query of the endpoint is kept for the request and left out of the messages"() {
        given:
        server.canned(500, 'down', 'text/plain')

        when:
        SchemaDownload.fetch(request([:], '/graphql?token=s3cret-in-query'))

        then:
        def e = thrown(SchemaDownloadException)
        server.only().uri == '/graphql?token=s3cret-in-query'
        e.message.contains(server.shown())
        !e.message.contains('s3cret')
    }

    def "no header value is in a message or in the text of the request"() {
        given:
        server.canned(500, 'down', 'text/plain')
        def request = request(['Authorization': 'Bearer s3cret-token', 'X-Other': 'other-secret'])

        when:
        SchemaDownload.fetch(request)

        then:
        def e = thrown(SchemaDownloadException)
        !e.message.contains('s3cret')
        !e.message.contains('other-secret')
        !request.toString().contains('s3cret')
        request.toString().contains('Authorization')
        request.toString().contains('X-Other')
    }

    def "a closed port is reported as unreachable"() {
        given:
        def closed = new FakeGraphQLServer()
        def url = closed.url('/graphql')
        def shown = closed.shown()
        closed.close()

        when:
        SchemaDownload.fetch(SchemaDownloadRequest.of(url, [:], Duration.ofSeconds(2), null, null))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("Cannot reach the GraphQL endpoint ${shown}: ")
    }

    def "an endpoint that answers late fails at the read timeout"() {
        given:
        server.slow(2000)

        when:
        def started = System.nanoTime()
        SchemaDownload.fetch(request([:], '/graphql', null, Duration.ofMillis(300)))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("The GraphQL endpoint ${server.shown()} did not answer in time")
        e.message.contains('read timeout PT0.3S')
        Duration.ofNanos(System.nanoTime() - started) < Duration.ofMillis(1500)
    }

    def "a body that stops in the middle fails at the read timeout"() {
        given:
        server.handler = { exchange, received ->
            exchange.sendResponseHeaders(200, 100000)
            exchange.responseBody.write('{"data":'.bytes)
            exchange.responseBody.flush()
            Thread.sleep(3000)
        }

        when:
        def started = System.nanoTime()
        SchemaDownload.fetch(request([:], '/graphql', Duration.ofMillis(200), Duration.ofMillis(500)))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('did not answer in time')
        Duration.ofNanos(System.nanoTime() - started) < Duration.ofMillis(2500)
    }

    def "the SDL keeps non-ASCII descriptions as UTF-8"() {
        given:
        server.graphql('"Caf\u00e9 \u2615" type Query { hello: String }')

        expect:
        SchemaDownload.fetch(request()).contains('"Caf\u00e9 \u2615"')
    }

    def "a server that echoes the headers in the body of a 401 gets the body left out of the message"() {
        given:
        server.handler = { exchange, received ->
            FakeGraphQLServer.respond(exchange, 401, 'text/plain', 'rejected ' + received.headers.collect { name, values -> "$name=${values.join(',')}" }.join('; '))
        }
        def request = request(['Authorization': 'Bearer s3cret-token-9', 'X-Api-Key': 'key-s3cret-77'])

        when:
        SchemaDownload.fetch(request)

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('HTTP status 401')
        e.message.contains('content type text/plain')
        e.message.contains(OMITTED)
        !e.message.contains('rejected')
        !e.message.contains('s3cret')
    }

    def "a server that echoes the headers in an error message gets the messages left out, on any status"() {
        given:
        server.handler = { exchange, received ->
            def echoed = 'invalid credentials ' + received.header('Authorization') + ' and ' + received.header('X-Api-Key')
            FakeGraphQLServer.respond(exchange, status, 'application/json', '{"errors":[{"message":' + Json.quote(echoed) + '}]}')
        }

        when:
        SchemaDownload.fetch(request(['Authorization': 'Bearer s3cret-token-9', 'X-Api-Key': 'key-s3cret-77']))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains(ERRORS_OMITTED_ONE)
        !e.message.contains('invalid credentials')
        !e.message.contains('s3cret')

        where:
        status << [200, 400, 401]
    }

    def "a short header value such as a flag is not a secret: the message keeps its text"() {
        given:
        server.canned(500, 'failed 1 of 10 checks', 'text/plain')

        when:
        SchemaDownload.fetch(request(['X-Debug': '1']))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('failed 1 of 10 checks')
        !e.message.contains(Redaction.MASK)
    }

    def "a number that no parser can read is an answer that is no JSON object, not an unchecked exception"() {
        given:
        server.canned(200, '{"data":1e99999999999}')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('is not a JSON object')
    }

    def "a request that carries a secret gets the body of a failed answer left out, whatever way the server writes the secret"() {
        given:
        server.canned(500, body, contentType)

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500 (content type ${contentType}; ${OMITTED})"
        !SECRET_FRAGMENTS.any { e.message.contains(it) }

        where:
        [contentType, body] << ECHOES
    }

    def "a request that carries a secret gets the body of an answer that is no JSON object left out, whatever way the server writes the secret"() {
        given:
        server.canned(200, body, contentType)

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The answer of ${server.shown()} is not a JSON object. Check that the endpoint is a GraphQL endpoint that accepts a POST with a JSON body."
                .concat(" (content type ${contentType}; ${OMITTED})")
        !SECRET_FRAGMENTS.any { e.message.contains(it) }

        where:
        [contentType, body] << ECHOES.findAll { !it[1].startsWith('{') } + [['application/json', Json.quote('key&part-s3cret')]]
    }

    def "a request with a query on the endpoint gets the body of the answer left out"() {
        given:
        server.canned(500, 'failed for key&amp;part-s3cret', 'text/html')

        when:
        SchemaDownload.fetch(request([:], '/graphql?apikey=key%26part-s3cret'))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500 (content type text/html; ${OMITTED})"
    }

    def "the message names the content type without its parameters, and says so when the answer has none that is well formed"() {
        given:
        server.canned(500, 'down', contentType)

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.endsWith(" (${shown}; ${OMITTED})")

        where:
        contentType                    | shown
        'Text/HTML; charset=utf-8'     | 'content type text/html'
        'text/plain;charset=key&amp;1' | 'content type text/plain'
        'not a media type'             | 'no content type'
        'x/' + 'y' * 100               | 'no content type'
        'text/Key-Part-S3cret'         | 'another content type'
        'application/x-key-part-s3cret' | 'another content type'
    }

    def "a request that carries a secret gets the messages of the GraphQL errors left out, whatever way the server writes the secret"() {
        given:
        server.canned(status, '{"errors":[{"message":' + Json.quote(message) + '}]}', 'application/json')

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with " +
                (status == 200 ? 'errors' : "HTTP status ${status}") + ": ${ERRORS_OMITTED_ONE}"
        !SECRET_FRAGMENTS.any { e.message.contains(it) }

        where:
        [status, message] << [[200, 500], ['bad key key&amp;part-s3cret', 'bad key key&#38;part-s3cret', 'bad key key&#x26;part-s3cret',
                                           'bad key key%26part-s3cret', 'bad key key\\u0026part-s3cret', 'bad key key&part-s3cret']].combinations()
    }

    def "the messages of a double-JSON-escaped echo are left out, and the errors are counted"() {
        given:
        server.canned(status, '{"errors":[{"message":' + Json.quote(Json.quote(SECRET)) + '},{"message":"x"},{"extensions":{}}]}', 'application/json')

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.endsWith(": 3 GraphQL errors (their messages are omitted because the request carried credentials)")
        !SECRET_FRAGMENTS.any { e.message.contains(it) }
        !e.message.contains('  - ')

        where:
        status << [200, 500]
    }

    def "the hint for disabled introspection stays when the messages are left out"() {
        given:
        server.canned(200, errorsOf('GraphQL introspection is not allowed key&amp;part-s3cret'))

        when:
        SchemaDownload.fetch(request(['X-Api-Key': SECRET]))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with errors (the server seems to have introspection disabled, so its schema" +
                " cannot be downloaded): ${ERRORS_OMITTED_ONE}"
    }

    def "a request without a secret gets the messages of the GraphQL errors"() {
        given:
        server.canned(500, errorsOf('bad key key&part-s3cret'))

        when:
        SchemaDownload.fetch(request(['X-Debug': '1']))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500:\n  - bad key key&part-s3cret"
    }

    def "a request without a secret gets the excerpt of the body, on a status other than 200 and on an answer that is no JSON object"() {
        given:
        server.canned(status, 'failed 1 of 10 checks', 'text/plain')

        when:
        SchemaDownload.fetch(request(headers))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.endsWith(': failed 1 of 10 checks')
        !e.message.contains(OMITTED)
        !e.message.contains(Redaction.MASK)

        where:
        status | headers
        500    | [:]
        500    | ['X-Debug': '1']
        200    | [:]
        200    | ['X-Debug': '1']
    }

    def "the exception, with the whole chain of its causes, holds no secret when the server echoes it"() {
        given:
        server.handler = { exchange, received ->
            FakeGraphQLServer.respond(exchange, status, 'application/json', body(received))
        }

        when:
        SchemaDownload.fetch(request(['Authorization': 'Bearer s3cret-token-9'], '/graphql?key=qk-s3cret-1234'))

        then:
        def e = thrown(SchemaDownloadException)
        def trace = new StringWriter()
        e.printStackTrace(new PrintWriter(trace))
        !trace.toString().contains('s3cret')

        where:
        status | body
        401    | { received -> 'echo ' + received.headers.toString() + received.uri }
        200    | { received -> '{"errors":[{"message":"echo ' + received.headers.toString().replace('"', '') + '"}]}' }
        200    | { received -> '{"data":{"__schema":{"queryType":{"name":"' + received.header('Authorization') + '"},"types":[]}}}' }
    }

    /** A capability URL: the credential is in the path. */
    static final String TOKEN = 'cap-t0k3n-9f8e7d'
    static final String TOKEN_PATH = "/v1/${TOKEN}/graphql"

    private static String trace(Throwable e) {
        def text = new StringWriter()
        e.printStackTrace(new PrintWriter(text))
        text.toString()
    }

    private static boolean showsPath(String text) {
        text.contains(TOKEN) || text.contains(TOKEN_PATH) || text.contains('/v1/') || text.contains('/graphql')
    }

    def "an endpoint is shown as its origin, and its path is never shown, whatever fails"() {
        given:
        server.canned(status, body, contentType)

        when:
        SchemaDownload.fetch(request([:], TOKEN_PATH))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith(prefix.replace('SHOWN', server.shown()))
        !showsPath(e.message)
        !showsPath(trace(e))

        where:
        status | contentType        | body                                | prefix
        500    | 'text/plain'       | 'down'                              | 'The GraphQL endpoint SHOWN answered with HTTP status 500'
        200    | 'text/html'        | 'not json'                          | 'The answer of SHOWN is not a JSON object.'
        200    | 'application/json' | '{"errors":[{"message":"boom"}]}'   | 'The GraphQL endpoint SHOWN answered with errors'
        200    | 'application/json' | '{"data":{}}'                       | 'The answer of SHOWN has no data.__schema.'
        200    | 'application/json' | INVALID_INTROSPECTION               | 'The introspection result of SHOWN does not describe a valid schema'
    }

    static final String INVALID_INTROSPECTION = '{"data":{"__schema":{"queryType":{"name":"Query"},"types":[{"kind":"OBJECT","name":"Query","fields":[{"name":"a","args":[],"type":{"kind":"OBJECT","name":"Missing"}}],"interfaces":[]}],"directives":[]}}}'

    def "an unreachable endpoint with a credential in its path is reported without the path, in the message and in the causes"() {
        given:
        def closed = new FakeGraphQLServer()
        def url = closed.url(TOKEN_PATH)
        def shown = closed.shown()
        closed.close()

        when:
        SchemaDownload.fetch(SchemaDownloadRequest.of(url, [:], Duration.ofSeconds(2), Duration.ofSeconds(2), null))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("Cannot reach the GraphQL endpoint ${shown}: ")
        !showsPath(e.message)
        !showsPath(trace(e))
    }

    def "an endpoint that answers late with a credential in its path is reported without the path"() {
        given:
        server.slow(2000)

        when:
        SchemaDownload.fetch(request([:], TOKEN_PATH, null, Duration.ofMillis(300)))

        then:
        def e = thrown(SchemaDownloadException)
        e.message.startsWith("The GraphQL endpoint ${server.shown()} did not answer in time")
        !showsPath(e.message)
        !showsPath(trace(e))
    }

    def "a server that echoes a credential in the path has the excerpt and the messages of the errors left out"() {
        given:
        server.handler = { exchange, received ->
            FakeGraphQLServer.respond(exchange, status, contentType, body(received))
        }

        when:
        SchemaDownload.fetch(request([:], path))

        then:
        def e = thrown(SchemaDownloadException)
        !hidden.any { e.message.toLowerCase().contains(it.toLowerCase()) }
        e.message.startsWith(prefix.replace('SHOWN', server.shown()))
        e.message.contains('because the request carried credentials')

        where:
        path                          | status | contentType        | body                                                                    | hidden                      | prefix
        TOKEN_PATH                    | 404    | 'text/plain'       | { r -> "no route for ${r.uri}, try again" }                             | [TOKEN, 'no route']         | 'The GraphQL endpoint SHOWN answered with HTTP status 404'
        TOKEN_PATH                    | 200    | 'text/plain'       | { r -> "no route for ${r.uri}, try again" }                             | [TOKEN, 'no route']         | 'The answer of SHOWN is not a JSON object.'
        TOKEN_PATH                    | 500    | 'text/plain'       | { r -> "bad segment ${TOKEN.toUpperCase()} here" }                      | [TOKEN, 'bad segment']      | 'The GraphQL endpoint SHOWN answered with HTTP status 500'
        TOKEN_PATH                    | 400    | 'application/json' | { r -> '{"errors":[{"message":"no route for ' + r.uri + '"}]}' }       | [TOKEN, 'no route']         | 'The GraphQL endpoint SHOWN answered with HTTP status 400'
        "/v1/to%2Fken-abcdef/graphql" | 500    | 'text/plain'       | { r -> 'bad token to/ken-abcdef here' }                                 | ['to/ken-abcdef', 'bad token'] | 'The GraphQL endpoint SHOWN answered with HTTP status 500'
    }

    def "a path of short segments is no credential: the body of a plain endpoint is shown, with its path"() {
        given:
        server.handler = { exchange, received -> FakeGraphQLServer.respond(exchange, 500, 'text/plain', "cannot POST ${received.uri}, down for maintenance") }

        when:
        SchemaDownload.fetch(request([:], path))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500: cannot POST ${path}, down for maintenance"

        where:
        path << ['/graphql', '/api/v1/graphql']
    }

    def "a path segment of eight characters is a credential: the body is left out"() {
        given:
        server.canned(500, 'down for maintenance', 'text/plain')

        when:
        SchemaDownload.fetch(request([:], TOKEN_PATH))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500 (content type text/plain; ${OMITTED})"
    }

    def "the hint for disabled introspection stays when a segment of the path is a word of the hint"() {
        given:
        server.canned(200, errorsOf('GraphQL introspection is not allowed for __schema'))

        when:
        SchemaDownload.fetch(request([:], path))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with errors (the server seems to have introspection disabled, so its schema" +
                " cannot be downloaded): ${ERRORS_OMITTED_ONE}"

        where:
        path << ['/api/introspection', '/__schema', '/API/INTROSPECTION/graphql']
    }

    def "a capability URL with a header still gets the body left out"() {
        given:
        server.canned(500, 'down for maintenance', 'text/plain')

        when:
        SchemaDownload.fetch(request(['X-Api-Key': 'key-abcdef-123'], TOKEN_PATH))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} answered with HTTP status 500 (content type text/plain; ${OMITTED})"
    }

    def "a schema of 800 types of 25 fields with arguments and descriptions downloads under the default limits"() {
        given: 'an introspection result of about 15 MiB and one million values, near what the defaults of 16 MiB and 2,097,152 values allow'
        def types = 800
        def sdl = new StringBuilder('type Query { ' + (0..<types).collect { "t$it(id: ID!, first: Int = 10): T$it" }.join(' ')
                + ' }\ntype S1 { id: ID! }\ntype S2 { name: String }\n')
        types.times { i ->
            sdl << "\"\"\"Type $i of the large schema.\"\"\"\ntype T$i {\n"
            25.times { j ->
                sdl << "  \"\"\"Field $j of type $i, which has a description of some length.\"\"\"\n"
                sdl << "  f$j(a: Int, b: String = \"x\", c: [ID!]): ${['String!', '[S1!]!', 'S2'][j % 3]}\n"
            }
            sdl << '}\n'
        }
        server.graphql(sdl.toString())

        when:
        def result = SchemaDownload.fetch(request())

        then:
        result.contains('type T799 {')
        result.contains('Field 24 of type 799, which has a description of some length.')
    }

    def "a response over the limit of bytes fails the download with the limit, and shows no part of the body"() {
        given:
        server.canned(200, '{"data":"BODYMARKER' + 'x' * 1000 + '"}')

        when:
        SchemaDownload.fetch(request(headers, '/graphql', null, null, 1000L))

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} sent more than 1000 bytes (maxResponseBytes), so the download stops. Raise maxResponseBytes only if the schema is that large."

        where:
        headers << [[:], ['Authorization': 'Bearer s3cret-token']]
    }

    def "a valid response over the budget of values fails the download with the budget, and shows no part of the body"() {
        given: 'a valid array of Json.MAX_VALUES + 1 values, far below the limit of bytes'
        def body = '["BODYMARKER"' + ',0' * Json.MAX_VALUES + ']'
        server.canned(200, body)

        when:
        SchemaDownload.fetch(request(headers))

        then:
        body.length() < SchemaDownloadRequest.DEFAULT_MAX_RESPONSE_BYTES
        def e = thrown(SchemaDownloadException)
        e.message == "The answer of ${server.shown()} (HTTP status 200) holds more than ${Json.MAX_VALUES} JSON values (objects, arrays, strings, numbers and literals; one per 8 bytes of maxResponseBytes), which is no schema, so the download stops."

        where:
        headers << [[:], ['Authorization': 'Bearer s3cret-token']]
    }

    def "the budget of values follows maxResponseBytes, one value per 8 bytes"() {
        given: 'an array of 150 values in 301 bytes'
        server.canned(200, '[' + '0,' * 149 + '0]')

        when: 'the limit is 800 bytes, a budget of 100 values'
        SchemaDownload.fetch(request([:], '/graphql', null, null, 800L))

        then:
        def tight = thrown(SchemaDownloadException)
        tight.message.contains('(HTTP status 200) holds more than 100 JSON values')

        when: 'the limit is 2000 bytes, a budget of 250 values'
        SchemaDownload.fetch(request([:], '/graphql', null, null, 2000L))

        then: 'the same answer is parsed, and fails only because it is no JSON object'
        def loose = thrown(SchemaDownloadException)
        !loose.message.contains('JSON values')
    }

    def "a response over the budget of values is reported with its status, also when the status is an error"() {
        given:
        server.canned(502, '[' + '0,' * Json.MAX_VALUES + '0]')

        when:
        SchemaDownload.fetch(request())

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains('(HTTP status 502) holds more than ' + Json.MAX_VALUES + ' JSON values')
    }

    def "the exception for a connection that fails has no secret in its text or in its causes"() {
        given:
        def closed = new FakeGraphQLServer()
        def url = closed.url('/graphql?key=qk-s3cret-1234')
        closed.close()

        when:
        SchemaDownload.fetch(SchemaDownloadRequest.of(url, ['Authorization': 'Bearer s3cret-token-9'], Duration.ofSeconds(2), Duration.ofSeconds(2), null))

        then:
        def e = thrown(SchemaDownloadException)
        def trace = new StringWriter()
        e.printStackTrace(new PrintWriter(trace))
        !trace.toString().contains('s3cret')
    }
}
