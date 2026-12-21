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
package io.micronaut.graphql.tools.maven

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import graphql.GraphQL
import groovy.json.JsonSlurper
import graphql.schema.GraphQLCodeRegistry
import graphql.schema.idl.MockedWiringFactory
import graphql.schema.idl.RuntimeWiring
import graphql.schema.idl.SchemaGenerator
import graphql.schema.idl.SchemaParser
import graphql.schema.visibility.NoIntrospectionGraphqlFieldVisibility

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A GraphQL endpoint on a free local port, for the specs of the download goal: a JDK HttpServer that runs the introspection query
 * of the client against a graphql-java schema, or answers a fixed status, and records the headers of every request.
 */
class FakeSchemaServer implements Closeable {

    static final String SDL = '''
        type Query {
          book(id: ID!): Book
          authors: [Author!]!
        }

        type Book {
          id: ID!
          title: String!
          author: Author!
        }

        type Author {
          name: String!
        }
    '''

    final HttpServer server
    /** The headers of each request, by name in lower case. */
    final List<Map<String, String>> requests = new CopyOnWriteArrayList<>()
    volatile Closure handler

    FakeSchemaServer(String sdl = SDL) {
        server = HttpServer.create(new InetSocketAddress(InetAddress.loopbackAddress, 0), 0)
        server.createContext('/') { HttpExchange exchange ->
            def body = new String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8)
            requests << exchange.requestHeaders.collectEntries { name, values -> [(name.toLowerCase()): values.first()] }
            try {
                handler.call(exchange, body)
            } catch (Throwable failure) {
                fail(exchange, failure)
            } finally {
                exchange.close()
            }
        }
        server.start()
        graphql(sdl)
    }

    String url(String path = '/graphql') {
        "http://127.0.0.1:${server.address.port}${path}"
    }

    /** The endpoint as a message shows it: the origin only, the path is never shown. */
    String shown() {
        "http://127.0.0.1:${server.address.port} (path not shown)"
    }

    /** Answers the introspection query by executing it against the schema; without introspection the server answers its errors. */
    FakeSchemaServer graphql(String sdl, boolean introspection = true) {
        def wiring = RuntimeWiring.newRuntimeWiring().wiringFactory(new MockedWiringFactory()).build()
        def schema = new SchemaGenerator().makeExecutableSchema(new SchemaParser().parse(sdl), wiring)
        if (!introspection) {
            def registry = GraphQLCodeRegistry.newCodeRegistry(schema.codeRegistry)
                    .fieldVisibility(NoIntrospectionGraphqlFieldVisibility.NO_INTROSPECTION_FIELD_VISIBILITY).build()
            schema = schema.transform { it.codeRegistry(registry) }
        }
        handler = { HttpExchange exchange, String body ->
            // a JSON parser, not a regular expression over the text: java.util.regex recurses once per character of a long string, and
            // overflows the 1 MiB stack that a cold dispatcher thread has on Linux
            def query = new JsonSlurper().parseText(body).query as String
            def result = GraphQL.newGraphQL(schema).build().execute(query)
            respond(exchange, 200, toJson(result.toSpecification()))
        }
        this
    }

    FakeSchemaServer canned(int status, String body) {
        handler = { HttpExchange exchange, String request -> respond(exchange, status, body) }
        this
    }

    /** Answers every request with the status and a body that repeats the headers of the request, as a server that echoes them does. */
    FakeSchemaServer echoing(int status) {
        handler = { HttpExchange exchange, String request ->
            respond(exchange, status, 'rejected ' + requests.last().toString())
        }
        this
    }

    /** Answers every request with the status and a body that repeats the path of the request, as a server that echoes its route does. */
    FakeSchemaServer echoingPath(int status) {
        handler = { HttpExchange exchange, String request ->
            respond(exchange, status, 'no route for ' + exchange.requestURI.rawPath + ', try again')
        }
        this
    }

    FakeSchemaServer slow(long millis) {
        def inner = handler
        handler = { HttpExchange exchange, String body ->
            Thread.sleep(millis)
            inner.call(exchange, body)
        }
        this
    }

    /**
     * Answers 500 with the class, the message and the stack trace of what the handler threw, so that the client shows the cause of a
     * failure of the server instead of an exchange that closed without an answer.
     */
    private static void fail(HttpExchange exchange, Throwable failure) {
        def trace = new StringWriter()
        failure.printStackTrace(new PrintWriter(trace))
        System.err.println("FakeSchemaServer handler failed: ${trace}")
        try {
            respond(exchange, 500, trace.toString(), 'text/plain; charset=utf-8')
        } catch (IOException ignored) {
            // the answer was already started, or the client has gone: the trace above is all that is left to show
        }
    }

    private static void respond(HttpExchange exchange, int status, String body, String contentType = 'application/json') {
        def bytes = body.getBytes(StandardCharsets.UTF_8)
        exchange.responseHeaders.add('Content-Type', contentType)
        exchange.sendResponseHeaders(status, bytes.length)
        exchange.responseBody.write(bytes)
    }

    private static String toJson(Object value) {
        switch (value) {
            case null: return 'null'
            case Map: return '{' + value.collect { key, member -> quote(key as String) + ':' + toJson(member) }.join(',') + '}'
            case Iterable: return '[' + value.collect { toJson(it) }.join(',') + ']'
            case CharSequence: return quote(value.toString())
            default: return value.toString()
        }
    }

    private static String quote(String text) {
        '"' + text.collect { String c ->
            switch (c) {
                case '"': return '\\"'
                case '\\': return '\\\\'
                case '\n': return '\\n'
                default: return c < ' ' ? String.format('\\u%04x', (int) c.charAt(0)) : c
            }
        }.join() + '"'
    }

    @Override
    void close() {
        server.stop(0)
    }
}
