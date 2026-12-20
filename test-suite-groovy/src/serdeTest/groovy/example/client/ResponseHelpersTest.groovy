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

import example.client.ExampleClient.Book
import example.client.ExampleClient.Partial
import io.micronaut.graphql.tools.client.GraphQLError
import io.micronaut.graphql.tools.client.GraphQLResponse
import io.micronaut.graphql.tools.client.GraphQLResponse.Outcome
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

/**
 * The helpers of a response, against the application: a partial result, the code of an error, and an error status.
 */
@MicronautTest
class ResponseHelpersTest extends Specification {

    @Inject
    ExampleClient client

    @Inject
    RequestRecorder recorder

    def 'a successful response gives its data and passes the status check'() {
        expect:
        // tag::success[]
        GraphQLResponse<List<Book>> response = client.allBooks()

        List<Book> books = response.requireSuccessStatus().requireData()

        books.size() == 5
        response.successStatus
        !response.hasErrors()
        !response.partial
        // end::success[]
    }

    def 'a partial result is returned by requireData and thrown by dataOrThrow'() {
        when:
        // tag::partial[]
        GraphQLResponse<Partial> response = client.partial()

        then:
        response.hasErrors()
        response.partial

        when:
        Partial data = response.requireData()

        then:
        data.introduced == 'introduced introduced'
        data.unreliable == null

        when:
        response.dataOrThrow()

        then:
        GraphQLErrorsException failure = thrown()
        failure.response.errors().first().path() == ['unreliable']
        // end::partial[]
    }

    def 'an error has its code and typed extensions'() {
        expect:
        // tag::error-code[]
        GraphQLResponse<Partial> response = client.partial()

        GraphQLError error = response.errors().first()

        error.code() == 'INTERNAL_ERROR'
        response.errorsWithCode('INTERNAL_ERROR') == [error]
        response.errorsWithCode('RATE_LIMITED').empty
        error.extension('classification', String) == Optional.of('DataFetchingException')
        error.extension('classification', Integer) == Optional.empty()
        // end::error-code[]
    }

    def 'an error status is a value until the status is required'() {
        when:
        recorder.rejectNext(1)
        // tag::error-status[]
        GraphQLResponse<List<Book>> response = client.allBooks()

        then:
        !response.successStatus
        response.httpResponse().code() == 400

        when:
        response.requireSuccessStatus()

        then:
        GraphQLTransportException failure = thrown()
        failure.status == 400
        failure.response.errors().first().message() == 'rejected by the test'
        // end::error-status[]

        cleanup:
        recorder.rejectNext(0)
    }

    def 'the outcome of a response is a success, a partial result or a failure'() {
        expect:
        // tag::outcome[]
        Outcome<Partial> outcome = client.partial().outcome()

        String summary = switch (outcome) {
            case Outcome.Success -> 'complete: ' + outcome.data.introduced
            case Outcome.Partial -> outcome.data.introduced + ' with ' + outcome.errors.size() + ' error'
            case Outcome.Failure -> 'failed: ' + outcome.errors.first().message()
        }

        summary == 'introduced introduced with 1 error'
        // end::outcome[]
    }

    def 'a response without data is a failure outcome'() {
        when:
        recorder.rejectNext(1)
        // tag::outcome-failure[]
        Outcome<List<Book>> outcome = client.allBooks().outcome()

        then:
        outcome instanceof Outcome.Failure
        outcome.errors.first().message() == 'rejected by the test'
        // end::outcome-failure[]

        cleanup:
        recorder.rejectNext(0)
    }

    def 'a success outcome holds the data of a response without errors'() {
        when:
        Outcome<List<Book>> outcome = client.allBooks().outcome()

        then:
        outcome instanceof Outcome.Success
        outcome.data.size() == 5
    }

}
