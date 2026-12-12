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
package io.micronaut.graphql.tools.client.descriptor

import io.micronaut.context.ApplicationContext
import io.micronaut.context.env.PropertySource
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.descriptor.Library.AddBook
import io.micronaut.graphql.tools.client.descriptor.Library.AddBookVariables
import io.micronaut.graphql.tools.client.descriptor.Library.Book
import io.micronaut.graphql.tools.client.descriptor.Library.BookAdded
import io.micronaut.graphql.tools.client.descriptor.Library.BookInput
import io.micronaut.graphql.tools.client.descriptor.Library.FindBook
import io.micronaut.graphql.tools.client.descriptor.Library.FindBookVariables
import io.micronaut.graphql.tools.client.descriptor.Library.Genre
import io.micronaut.graphql.tools.client.descriptor.Library.ShelfSummary
import io.micronaut.graphql.tools.client.descriptor.Library.Summary
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.serde.ObjectMapper
import jakarta.inject.Inject
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

class OperationDescriptorSpec extends Specification {

    @Shared @AutoCleanup EmbeddedServer server = ApplicationContext.run(EmbeddedServer, ['micronaut.server.port': -1])
    @Shared ApplicationContext context = server.applicationContext.tap {
        it.environment.addPropertySource(PropertySource.of(['micronaut.http.services.library.url': "http://localhost:${server.port}"]))
    }
    @Shared LibraryController library = context.getBean(LibraryController)
    @Shared ObjectMapper mapper = context.getBean(ObjectMapper)
    @Shared GraphQLHttpClient client = context.getBean(Holder).client

    private static FindBook find(String id) {
        new FindBook(new FindBookVariables(id))
    }

    void "a query, a mutation and a subscription descriptor expose the name, the kind, the document and the hash"() {
        expect:
        descriptor.name == name
        descriptor.kind == kind
        descriptor.document.startsWith(prefix)
        descriptor.hash.length() == 64

        where:
        descriptor                                                  | name           | kind                       | prefix
        find('1')                                                   | 'FindBook'     | OperationType.QUERY        | 'query FindBook('
        new AddBook(new AddBookVariables(new BookInput('t', Genre.NOVEL), null)) | 'AddBook' | OperationType.MUTATION | 'mutation AddBook('
        new BookAdded()                                             | 'BookAdded'    | OperationType.SUBSCRIPTION | 'subscription BookAdded'
    }

    void "the decoder of the data reads the value of the root field, or the data object when there is more than one root field"() {
        expect:
        find('1').decodeData(mapper, '{"book":{"id":"1","title":"Dune","genre":"NOVEL","tags":["a",null]}}') ==
                new Book('1', 'Dune', Genre.NOVEL, ['a', null])
        find('1').decodeData(mapper, '{"book":null}') == null
        find('1').decodeData(mapper, '{}') == null
        find('1').decodeData(mapper, 'null') == null
        new ShelfSummary().decodeData(mapper, '{"books":3,"latest":{"id":"2","title":"T","genre":"POETRY"}}'.getBytes(StandardCharsets.UTF_8)) ==
                new Summary(3, new Book('2', 'T', Genre.POETRY, null))
    }

    void "the decoder of a response reads the data, the errors and the extensions without a client"() {
        when:
        GraphQLResponse<Book> response = find('1').decodeResponse(mapper, '''{"data":{"book":null},
            "errors":[{"message":"No book","locations":[{"line":1,"column":9}],"path":["book",0],"extensions":{"code":"NOT_FOUND"}}],
            "extensions":{"cost":5},"ignored":true}''')

        then:
        response.hasData()
        response.data() == null
        response.errors() == [new io.micronaut.graphql.tools.client.GraphQLError('No book',
                [new io.micronaut.graphql.tools.client.GraphQLError.Location(1, 9)], ['book', 0], [code: 'NOT_FOUND'])]
        response.extensions() == [cost: 5]
        response.httpResponse() == null

        when:
        def failed = find('1').decodeResponse(mapper, '{"errors":[{"message":"Bad"}]}')

        then: 'a response without data entry is told from one with a null data'
        !failed.hasData()
        failed.errors()*.message() == ['Bad']
    }

    void "the decoder of a streamed payload reads each payload of a subscription"() {
        given:
        OperationDescriptor<?, Book> subscription = new BookAdded()

        when:
        def first = subscription.decodePayload(mapper, '{"data":{"bookAdded":{"id":"1","title":"A","genre":"NOVEL"}}}')
        def second = subscription.decodePayload(mapper, '{"data":{"bookAdded":{"id":"2","title":"B","genre":"POETRY","tags":["x"]}},"extensions":{"seq":2}}'
                .getBytes(StandardCharsets.UTF_8))
        def failure = subscription.decodePayload(mapper, '{"errors":[{"message":"Gone"}]}')

        then:
        first.data() == new Book('1', 'A', Genre.NOVEL, null)
        second.data() == new Book('2', 'B', Genre.POETRY, ['x'])
        second.extensions() == [seq: 2]
        failure.data() == null
        !failure.hasData()
        failure.errors()*.message() == ['Gone']
    }

    void "a body that is not a response of the operation is a decode error"() {
        when:
        find('1').decodeResponse(mapper, body)

        then:
        def e = thrown(GraphQLClientException)
        e.code == 'decode-error'

        where:
        body << ['{"data":', '[]', '{"data":{"book":{},"other":1}}', '{"data":{"book":{"id":{"x":1}}}}', '{"data":{"book":[1]}}']
    }

    void "the decoder of the descriptor and the codec of the client read the same envelope"() {
        given:
        def codec = context.getBean(io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec)
        def bytes = body.getBytes(StandardCharsets.UTF_8)

        expect:
        find('1').decodeResponse(mapper, bytes) == codec.decodeUnwrapped(bytes, FindBook.RESULT)
        new ShelfSummary().decodeResponse(mapper, bytes) == codec.decode(bytes, ShelfSummary.RESULT)

        where:
        body << ['{"data":null}', '{"errors":[{"message":"m","locations":[{"line":2,"column":3}],"path":["book",1,"title"],"extensions":{"k":[1,"a"]}}]}',
                 '{"data":{"book":null},"errors":[{"message":"m"}],"extensions":{"a":{"b":2}}}', '{"extensions":{"only":true}}', '{}', '{"data":{}}']
    }

    void "the request body that the descriptor writes has the document, the name and the variables that are set"() {
        expect:
        mapper.readValue(find('7').encodeRequest(mapper), Object) ==
                [query: FindBook.DOCUMENT, operationName: 'FindBook', variables: [id: '7']]
        mapper.readValue(new AddBook(new AddBookVariables(new BookInput('t', Genre.POETRY), null)).encodeRequest(mapper), Object).variables ==
                [input: [title: 't', genre: 'POETRY']]
    }

    void "the client executes a query descriptor and returns the typed data and the envelope"() {
        when:
        GraphQLResponse<Book> response = client.executeBlocking(find('7'))

        then:
        response.dataOrThrow() == new Book('7', 'Dune', Genre.NOVEL, ['a', null])
        response.hasData()
        response.errors().empty
        response.httpResponse().code() == 200
        response.httpResponse().header('X-Library') == 'yes'
        library.last() == [query: FindBook.DOCUMENT, operationName: 'FindBook', variables: [id: '7']]
    }

    void "the client executes a mutation descriptor and returns the typed data, the extensions and the status"() {
        when:
        def response = client.executeBlocking(new AddBook(new AddBookVariables(new BookInput('Emma', Genre.NOVEL), null)))

        then:
        response.data() == new Book('7', 'Emma', Genre.NOVEL, null)
        response.extensions() == [cost: 2, dryRun: false]
        response.httpResponse().code() == 200
        library.last().operationName == 'AddBook'
        library.last().variables == [input: [title: 'Emma', genre: 'NOVEL']]

        when:
        def dry = client.executeBlocking(new AddBook(new AddBookVariables(new BookInput('Emma', Genre.NOVEL), true)))

        then:
        dry.extensions().dryRun == true
        library.last().variables.dryRun == true
    }

    void "the envelope of a response with errors carries them and the data that came with them"() {
        when:
        def response = client.executeBlocking(find('missing'))

        then:
        response.hasData()
        response.data() == null
        response.errors()*.message() == ['No book missing']
        response.errors()[0].path() == ['book']
        response.errors()[0].extensions() == [code: 'NOT_FOUND']

        when:
        response.dataOrThrow()

        then:
        thrown(GraphQLErrorsException)
    }

    void "the response of a status with a GraphQL body is the envelope, with its status"() {
        when:
        def response = client.executeBlocking(new ShelfSummary())

        then: 'several root fields are the data object'
        response.data() == new Summary(3, null)

        when:
        def unknown = client.executeBlocking(new Unknown())

        then:
        unknown.httpResponse().code() == 400
        unknown.errors()*.message() == ['Unknown operation']
        !unknown.hasData()
    }

    void "the asynchronous and the reactive variants and the customizer send the descriptor too"() {
        when:
        def async = client.executeAsync(find('1'), { it.header('X-Tenant', 'books') }).get()
        def reactive = Mono.from(client.execute(find('2'))).block()

        then:
        async.data().id() == '1'
        reactive.data().id() == '2'
        library.last().variables == [id: '2']
    }

    void "a session sends a descriptor with its headers"() {
        when:
        def session = client.newSession(['Cookie': 'sid=1'])
        def response = session.executeBlocking(find('3'))

        then:
        response.data().id() == '3'
        library.cookie() == 'sid=1'
    }

    void "a subscription is not sent over HTTP"() {
        when:
        client.executeBlocking(new BookAdded())

        then:
        thrown(IllegalArgumentException)

        when:
        client.executeAsync(new BookAdded()).get()

        then:
        def e = thrown(java.util.concurrent.ExecutionException)
        e.cause instanceof IllegalArgumentException
    }

    void "a transport of the consumer posts the document and decodes the reply with the descriptor, without the client"() {
        given:
        def operation = find('9')
        def http = HttpClient.newHttpClient()
        def request = HttpRequest.newBuilder(URI.create("http://localhost:${server.port}/library/graphql"))
                .header('Content-Type', 'application/json')
                .POST(HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString([query: operation.document, operationName: operation.name, variables: operation.variables])))
                .build()

        when:
        def reply = http.send(request, HttpResponse.BodyHandlers.ofString())
        def decoded = operation.decodeResponse(mapper, reply.body())

        then:
        reply.statusCode() == 200
        library.last().query == FindBook.DOCUMENT
        decoded.data() == new Book('9', 'Dune', Genre.NOVEL, ['a', null])
        decoded.httpResponse() == null
    }

    static class Unknown implements OperationDescriptor<Map, Map> {
        String getName() { 'Unknown' }
        OperationType getKind() { OperationType.QUERY }
        String getDocument() { '{ nothing }' }
        String getHash() { '0' * 64 }
        Map getVariables() { [:] }
        io.micronaut.core.type.Argument<Map> getResultType() { io.micronaut.core.type.Argument.of(Map) }
        String getRootField() { null }
    }

    @jakarta.inject.Singleton
    static class Holder {
        @Inject @GraphQLClient(id = 'library', endpoint = '/library/graphql') GraphQLHttpClient client
    }
}
