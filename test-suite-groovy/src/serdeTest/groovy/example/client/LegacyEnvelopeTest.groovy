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
package example.client

import example.codegen.legacy.model.AllBooksQuery
import example.codegen.legacy.model.PartialQuery
import io.micronaut.context.annotation.Property
import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.graphql.tools.client.GraphQLSession
import io.micronaut.graphql.tools.client.annotation.GraphQLClient
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.http.HttpHeaders
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import io.micronaut.http.annotation.ResponseFilter
import io.micronaut.http.annotation.ServerFilter
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

/**
 * The envelope of a legacy-style call and the wrapper of the application over a session.
 */
@MicronautTest
@Property(name = 'micronaut.graphql.tools.client.max-session-cookies', value = '2')
@Property(name = 'micronaut.graphql.tools.client.max-session-cookie-bytes', value = '8')
class LegacyEnvelopeTest extends Specification {

    @Inject
    @GraphQLClient('/')
    GraphQLHttpClient http

    @Inject
    RequestRecorder recorder

    def 'a session rejects oversized cookies and evicts the oldest at its configured limit'() {
        given:
        def session = http.newSession()
        def operation = AllBooksQuery.builder().build()

        when:
        session.executeBlocking(operation) { it.header('X-Test-Set-Cookie', 'a=1') }
        session.executeBlocking(operation) { it.header('X-Test-Set-Cookie', 'b=2') }
        session.executeBlocking(operation) { it.header('X-Test-Set-Cookie', 'big=12345') }
        session.executeBlocking(operation) { it.header('X-Test-Set-Cookie', 'c=3') }

        then:
        recorder.header('Cookie') == 'a=1; b=2'

        when:
        session.executeBlocking(operation)

        then:
        recorder.header('Cookie') == 'b=2; c=3'
    }

    @ServerFilter('/graphql')
    static class CookieResponse {
        @ResponseFilter
        void setCookie(HttpRequest<?> request, MutableHttpResponse<?> response) {
            request.headers.getAll('X-Test-Set-Cookie').each { response.header(HttpHeaders.SET_COOKIE, it) }
        }
    }

    def 'a clean response has no errors and a response with errors has them and the partial data'() {
        expect:
        // tag::envelope[]
        def clean = http.executeBlocking(AllBooksQuery.builder().build())

        clean.data.allBooks().size() == 5
        clean.errors.empty
        clean.getErrors() == null

        def partial = http.executeBlocking(PartialQuery.builder().build())

        partial.getErrors()[0].path()[0] == 'unreliable'
        partial.data.unreliable() == null
        !partial.data.introduced().empty
        // end::envelope[]
    }

    def 'the wrapper of the application sends the header keeps the cookie and maps the errors'() {
        when:
        // tag::wrapper-use[]
        def api = new LibraryApi(http, 'books')

        def data = api.call(AllBooksQuery.builder().build())

        then:
        data.allBooks().size() == 5
        recorder.header('X-Tenant') == 'books'
        api.cookies()[0].name() == 'sid'

        when:
        api.call(AllBooksQuery.builder().build())

        then:
        recorder.header('Cookie') == 'sid=abc'

        when:
        api.signOut()
        api.call(AllBooksQuery.builder().build())

        then:
        recorder.header('Cookie') == null

        when:
        api.call(PartialQuery.builder().build())

        then:
        LibraryApiException failure = thrown()
        failure.errors[0].path()[0] == 'unreliable'
        failure.partialData != null
        // end::wrapper-use[]
    }

    def 'the wrapper returns its own response class with the status and a header of the reply'() {
        when:
        // tag::wrapper-status[]
        def api = new LibraryApi(http, 'books', [GraphQLSession.Cookie.of('lang', 'en')])

        LibraryResult<AllBooksQuery.Data> clean = api.execute(AllBooksQuery.builder().build())

        then:
        recorder.header('Cookie') == 'lang=en'
        clean.data.allBooks().size() == 5
        clean.errors == null
        !clean.hasErrors()
        clean.status == 200
        clean.contentType.contains('json')

        when:
        LibraryResult<PartialQuery.Data> partial = api.execute(PartialQuery.builder().build())

        then:
        partial.hasErrors()
        partial.errors[0].path()[0] == 'unreliable'
        partial.data.unreliable() == null
        // end::wrapper-status[]
    }

    def 'a reply below GraphQL is the exception of the application with the status'() {
        given:
        def api = new LibraryApi(http, 'books')

        when:
        // tag::wrapper-transport-error[]
        recorder.failNext(1)
        api.execute(AllBooksQuery.builder().build())

        then:
        LibraryApiException failure = thrown()
        failure.status == 503
        failure.cause instanceof GraphQLTransportException
        // end::wrapper-transport-error[]

        cleanup:
        recorder.failNext(0)
    }

    def 'a non-success reply with a GraphQL body is a response with its errors and status'() {
        given:
        def api = new LibraryApi(http, 'books')

        when:
        recorder.rejectNext(1)
        LibraryResult<AllBooksQuery.Data> result = api.execute(AllBooksQuery.builder().build())

        then:
        result.status == 400
        result.hasErrors()
        result.errors[0].message == 'rejected by the test'
        result.data == null

        cleanup:
        recorder.rejectNext(0)
    }
}
