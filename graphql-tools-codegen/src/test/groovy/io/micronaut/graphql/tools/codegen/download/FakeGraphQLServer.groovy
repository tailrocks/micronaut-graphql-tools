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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import graphql.GraphQL
import graphql.schema.GraphQLCodeRegistry
import graphql.schema.GraphQLSchema
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import graphql.schema.visibility.NoIntrospectionGraphqlFieldVisibility

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A GraphQL endpoint on a free local port: a JDK HttpServer that answers the way its handler says, and records what it received.
 * {@link #graphql} runs the introspection query of the client against a real graphql-java schema, so the answers are what a server
 * built on graphql-java gives; {@link #canned} answers a fixed status and body.
 */
class FakeGraphQLServer implements Closeable {

    /** What the server saw of one request. */
    static class Received {
        String method
        String uri
        Map<String, List<String>> headers
        String body

        String header(String name) {
            headers.find { key, value -> key.equalsIgnoreCase(name) }?.value?.first()
        }
    }

    final HttpServer server
    final List<Received> requests = new CopyOnWriteArrayList<>()
    volatile Closure<Void> handler

    FakeGraphQLServer() {
        server = HttpServer.create(new InetSocketAddress(InetAddress.loopbackAddress, 0), 0)
        server.createContext('/', { HttpExchange exchange ->
            def received = new Received(method: exchange.requestMethod, uri: exchange.requestURI.toString(),
                    headers: new LinkedHashMap<>(exchange.requestHeaders),
                    body: new String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8))
            requests << received
            try {
                handler.call(exchange, received)
            } finally {
                exchange.close()
            }
        })
        server.start()
        graphql(Schemas.BOOKS)
    }

    /** The only request that the server has seen. */
    Received only() {
        assert requests.size() == 1: "Expected one request, the server saw ${requests.size()}"
        requests[0]
    }

    String url(String path = '/graphql') {
        "http://127.0.0.1:${server.address.port}${path}"
    }

    /** The endpoint as a message shows it: the origin only, the path is never shown. */
    String shown() {
        "http://127.0.0.1:${server.address.port} (path not shown)"
    }

    /** Answers the introspection query with graphql-java executing it against the schema. */
    FakeGraphQLServer graphql(String sdl, boolean introspection = true) {
        def schema = Schemas.schema(sdl, introspection)
        handler = { HttpExchange exchange, Received received ->
            def query = Json.parse(received.body).query
            def result = GraphQL.newGraphQL(schema).build().execute(query as String)
            respond(exchange, 200, 'application/json', toJson(result.toSpecification()))
        }
        this
    }

    /** Answers every request with the status and the body. */
    FakeGraphQLServer canned(int status, String body, String contentType = 'application/json', Map<String, String> headers = [:]) {
        handler = { HttpExchange exchange, Received received ->
            headers.each { name, value -> exchange.responseHeaders.add(name, value) }
            respond(exchange, status, contentType, body)
        }
        this
    }

    /**
     * Answers like a server of an older specification: a query that gives {@code includeDeprecated} to {@code args} or
     * {@code inputFields} fails its validation with the status and no data, any other query is executed.
     */
    FakeGraphQLServer rejectingInputValueDeprecation(String sdl, int status = 200) {
        graphql(sdl)
        def inner = handler
        handler = { HttpExchange exchange, Received received ->
            def query = Json.parse(received.body).query as String
            if (query =~ /(args|inputFields)\(includeDeprecated/) {
                respond(exchange, status, 'application/json',
                        '{"errors":[{"message":"Validation error (UnknownArgument@[__schema/types/fields/args]) : Unknown field argument includeDeprecated","extensions":{"classification":"ValidationError"}}]}')
            } else {
                inner.call(exchange, received)
            }
        }
        this
    }

    /** Answers after the delay, so that a read timeout shorter than it expires. */
    FakeGraphQLServer slow(long millis) {
        def inner = handler
        handler = { HttpExchange exchange, Received received ->
            Thread.sleep(millis)
            inner.call(exchange, received)
        }
        this
    }

    /** The JSON text of maps, lists, strings, numbers, booleans and null, which is all that a result specification holds. */
    static String toJson(Object value) {
        switch (value) {
            case null: return 'null'
            case Map: return '{' + value.collect { key, member -> Json.quote(key as String) + ':' + toJson(member) }.join(',') + '}'
            case Iterable: return '[' + value.collect { toJson(it) }.join(',') + ']'
            case CharSequence: return Json.quote(value.toString())
            default: return value.toString()
        }
    }

    static void respond(HttpExchange exchange, int status, String contentType, String body) {
        def bytes = body.getBytes(StandardCharsets.UTF_8)
        exchange.responseHeaders.add('Content-Type', contentType)
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length)
        if (bytes.length > 0) {
            exchange.responseBody.write(bytes)
        }
    }

    @Override
    void close() {
        server.stop(0)
    }
}

/** The schemas of the specs, built by graphql-java. */
class Schemas {

    static final String BOOKS = '''
        "A library of books."
        schema { query: Query mutation: Mutation }

        scalar DateTime

        directive @auth(role: String! = "USER") on FIELD_DEFINITION | OBJECT
        directive @tag(name: String!) repeatable on OBJECT | INTERFACE

        "The root of every query."
        type Query {
            search(term: String!, first: Int = 10, after: String): [SearchResult!]!
            book(id: ID!): Book
            authors: [Author!]!
        }

        type Mutation {
            addBook(input: BookInput!): Book! @auth(role: "ADMIN")
        }

        interface Node { id: ID! }

        "A book."
        type Book implements Node @tag(name: "catalog") {
            id: ID!
            title: String!
            subtitle: String @deprecated(reason: "Use title.")
            author: Author!
            format: Format!
            publishedAt: DateTime
        }

        type Author implements Node {
            id: ID!
            name: String!
            books: [Book!]!
        }

        union SearchResult = Book | Author

        enum Format { PAPERBACK HARDCOVER EBOOK AUDIO }

        input BookInput {
            title: String!
            authorId: ID!
            format: Format = PAPERBACK
        }
    '''

    /** The same schema as {@link #BOOKS}, declared in another order, with the fields of a type in another order. */
    static final String BOOKS_REORDERED = '''
        input BookInput {
            format: Format = PAPERBACK
            authorId: ID!
            title: String!
        }

        enum Format { AUDIO EBOOK HARDCOVER PAPERBACK }

        union SearchResult = Author | Book

        type Author implements Node {
            books: [Book!]!
            name: String!
            id: ID!
        }

        "A book."
        type Book implements Node @tag(name: "catalog") {
            publishedAt: DateTime
            format: Format!
            author: Author!
            subtitle: String @deprecated(reason: "Use title.")
            title: String!
            id: ID!
        }

        interface Node { id: ID! }

        type Mutation {
            addBook(input: BookInput!): Book! @auth(role: "ADMIN")
        }

        "The root of every query."
        type Query {
            authors: [Author!]!
            book(id: ID!): Book
            search(after: String, first: Int = 10, term: String!): [SearchResult!]!
        }

        directive @tag(name: String!) repeatable on OBJECT | INTERFACE
        directive @auth(role: String! = "USER") on FIELD_DEFINITION | OBJECT

        scalar DateTime

        "A library of books."
        schema { mutation: Mutation query: Query }
    '''

    /**
     * The SDL without the definitions of the two directives that graphql-java declares in every schema it serves, whose presence
     * depends on its version: the text that a spec compares is then the same on every graphql-java line the build runs.
     */
    static String withoutEngineDirectives(String sdl) {
        sdl.split('\n\n').findAll { block ->
            !block.contains('directive @defer(') && !block.contains('directive @experimental_disableErrorPropagation')
        }.join('\n\n')
    }

    static final String DEPRECATED_MEMBERS = '''
        type Query {
            find(filter: Filter, legacy: Int @deprecated(reason: "Use filter.")): String
        }
        input Filter {
            name: String
            old: String @deprecated(reason: "Use name.")
        }
    '''

    static final String MINIMAL = '''
        type Query { hello: String }
    '''

    static GraphQLSchema schema(String sdl, boolean introspection = true) {
        def registry = new SchemaParser().parse(sdl)
        def wiring = RuntimeWiring.newRuntimeWiring()
                .wiringFactory(new graphql.schema.idl.MockedWiringFactory())
                .build()
        def schema = new SchemaGenerator().makeExecutableSchema(registry, wiring)
        if (!introspection) {
            def codeRegistry = GraphQLCodeRegistry.newCodeRegistry(schema.codeRegistry)
                    .fieldVisibility(NoIntrospectionGraphqlFieldVisibility.NO_INTROSPECTION_FIELD_VISIBILITY).build()
            schema = schema.transform { it.codeRegistry(codeRegistry) }
        }
        schema
    }
}
