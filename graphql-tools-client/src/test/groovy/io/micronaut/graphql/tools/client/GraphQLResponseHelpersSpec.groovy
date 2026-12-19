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
package io.micronaut.graphql.tools.client

import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException
import io.micronaut.graphql.tools.client.exceptions.GraphQLErrorsException
import io.micronaut.graphql.tools.client.exceptions.GraphQLTransportException
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.core.convert.ConversionService
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.simple.SimpleHttpHeaders
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.beans.Introspector
import java.nio.charset.StandardCharsets

/**
 * The helpers of {@link GraphQLResponse}, {@link GraphQLError} and {@link GraphQLTransportException#getResponse()} that spare a caller the
 * null checks, the partial-data checks, the code lookups and the status check.
 */
class GraphQLResponseHelpersSpec extends Specification {

    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared GraphQLCodec codec = context.getBean(GraphQLCodec)

    private static GraphQLResponse<String> response(String data, boolean hasData, List<GraphQLError> errors, HttpResponse<?> http = null) {
        new GraphQLResponse<String>(data, hasData, errors, null, http)
    }

    /** A response with any status, also one that {@link HttpStatus} does not define. */
    private HttpResponse<?> answered(int status) {
        Stub(HttpResponse) {
            code() >> status
            getHeaders() >> new SimpleHttpHeaders(ConversionService.SHARED)
            getBody(byte[]) >> Optional.empty()
        }
    }

    void "hasErrors tells a response with errors from one without"() {
        expect:
        !response('x', true, null).hasErrors()
        !response(null, false, []).hasErrors()
        response(null, false, [GraphQLError.of('boom')]).hasErrors()
        response('x', true, [GraphQLError.of('boom')]).hasErrors()
    }

    void "a response is partial only when it has data and errors"() {
        expect:
        response('x', true, [GraphQLError.of('boom')]).partial
        !response('x', true, []).partial
        !response(null, false, [GraphQLError.of('boom')]).partial
        !response(null, true, [GraphQLError.of('boom')]).partial
        !response(null, true, []).partial
    }

    void "requireData returns the data of a response without errors"() {
        expect:
        response('x', true, []).requireData() == 'x'
    }

    void "requireData returns the data of a partial result, where dataOrThrow throws with the response"() {
        given:
        def partial = response('x', true, [GraphQLError.of('boom')])

        expect:
        partial.requireData() == 'x'

        when:
        partial.dataOrThrow()

        then:
        def e = thrown(GraphQLErrorsException)
        e.errors == partial.errors()
        e.response.is(partial)
    }

    void "requireData throws the errors exception with the response when the data is #shape and there are errors"() {
        given:
        def failed = response(null, hasData, [GraphQLError.of('boom')])

        when:
        failed.requireData()

        then:
        def e = thrown(GraphQLErrorsException)
        e.errors == failed.errors()
        e.response.is(failed)

        where:
        shape    | hasData
        'null'   | true
        'absent' | false
    }

    void "requireData throws a no-data failure when the data is null without errors, where dataOrThrow returns null"() {
        given:
        def nullData = response(null, true, [])

        expect:
        nullData.dataOrThrow() == null

        when:
        nullData.requireData()

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.NO_DATA
        e.message == '[no-data] The response carried no data: the data is null'
    }

    void "requireData throws a no-data failure when the response has no data entry and no errors, as dataOrThrow does"() {
        given:
        def absent = response(null, false, [])

        when:
        absent.requireData()

        then:
        def e = thrown(GraphQLClientException)
        e.code == GraphQLClientException.NO_DATA

        when:
        absent.dataOrThrow()

        then:
        thrown(GraphQLClientException)
    }

    void "a response without an http response has a success status and requireSuccessStatus returns it"() {
        given:
        def bare = response('x', true, [])

        expect:
        bare.successStatus
        bare.requireSuccessStatus().is(bare)
    }

    void "a #status status has a success status: #success"() {
        given:
        def response = response('x', true, [], answered(status))

        expect:
        response.successStatus == success

        where:
        status | success
        200    | true
        204    | true
        299    | true
        301    | false
        400    | false
        404    | false
        500    | false
    }

    void "requireSuccessStatus returns a response of a 2xx status"() {
        given:
        def ok = response('x', true, [], HttpResponse.ok())

        expect:
        ok.requireSuccessStatus().is(ok)
    }

    void "requireSuccessStatus throws a transport failure that carries the decoded response for a 4xx status with a GraphQL body"() {
        given:
        def body = '{"errors":[{"message":"overloaded","extensions":{"code":"BUSY"}}]}'
        def decoded = codec.decode(body.getBytes(StandardCharsets.UTF_8), Argument.of(String))
                .withHttpResponse(HttpResponse.status(HttpStatus.TOO_MANY_REQUESTS).header('Retry-After', '7').body(body.getBytes(StandardCharsets.UTF_8)))

        when:
        decoded.requireSuccessStatus()

        then:
        def e = thrown(GraphQLTransportException)
        e.code == 'transport-error'
        e.status == 429
        !e.timeout
        e.headers.get('Retry-After') == '7'
        e.body == body
        e.response.is(decoded)
        e.response.errors()*.code() == ['BUSY']
        e.message == '[transport-error] The server answered 429: the status is an error (requireSuccessStatus) and the body holds GraphQL errors: overloaded'
    }

    void "requireSuccessStatus throws for a 520 status and says so when the body holds data"() {
        given:
        def withData = response('x', true, [], answered(520))

        when:
        withData.requireSuccessStatus()

        then:
        def e = thrown(GraphQLTransportException)
        e.status == 520
        e.body == ''
        e.response.is(withData)
        e.message == '[transport-error] The server answered 520: the status is an error (requireSuccessStatus) and the body holds GraphQL data'
    }

    void "an exception that is not built from a GraphQL body has no response"() {
        expect:
        new GraphQLTransportException('m', 502, null, 'Bad Gateway', false, null).response == null
        new GraphQLTransportException('m', 502, null, false, null).response == null
        new GraphQLTransportException('m', 502, null, 'b', GraphQLResponse.class.cast(null), false, null).response == null
    }

    void "errorsWithCode lists the errors of a code in order"() {
        given:
        def a = new GraphQLError('a', null, null, [code: 'X'])
        def b = new GraphQLError('b', null, null, [code: 'Y'])
        def c = new GraphQLError('c', null, null, [code: 'X'])
        def d = GraphQLError.of('d')
        def e = new GraphQLError('e', null, null, [code: 42])
        def all = response(null, false, [a, b, c, d, e])

        expect:
        all.errorsWithCode('X') == [a, c]
        all.errorsWithCode('Y') == [b]
        all.errorsWithCode('42').empty
        all.errorsWithCode('Z').empty
        response('x', true, []).errorsWithCode('X').empty
    }

    void "errorsWithCode rejects a null code"() {
        when:
        response('x', true, []).errorsWithCode(null)

        then:
        thrown(NullPointerException)
    }

    void "code reads a string code of the extensions and nothing else"() {
        expect:
        new GraphQLError('m', null, null, [code: 'NOT_FOUND']).code() == 'NOT_FOUND'
        new GraphQLError('m', null, null, [code: 42]).code() == null
        new GraphQLError('m', null, null, [code: null]).code() == null
        new GraphQLError('m', null, null, [code: ['X']]).code() == null
        new GraphQLError('m', null, null, [other: 'X']).code() == null
        GraphQLError.of('m').code() == null
    }

    void "extension returns a value that is an instance of the type"() {
        given:
        def error = new GraphQLError('m', null, null, [retryAfter: 7, code: 'X', details: [a: 1], none: null])

        expect:
        error.extension('retryAfter', Integer) == Optional.of(7)
        error.extension('retryAfter', Number) == Optional.of(7)
        error.extension('retryAfter', String) == Optional.empty()
        error.extension('code', String) == Optional.of('X')
        error.extension('details', Map) == Optional.of([a: 1])
        error.extension('none', Object) == Optional.empty()
        error.extension('missing', Object) == Optional.empty()
    }

    void "the code is not a property of the error: the components, the string form and the bean properties are unchanged"() {
        given:
        def error = new GraphQLError('m', [], [], [code: 'X'])

        expect:
        GraphQLError.recordComponents*.name == ['message', 'locations', 'path', 'extensions']
        error.toString() == 'GraphQLError[message=m, locations=[], path=[], extensions={code=X}]'
        Introspector.getBeanInfo(GraphQLError).propertyDescriptors*.name.toSet() == ['class', 'message', 'locations', 'path', 'extensions'].toSet()
    }

    void "an error that is decoded from a body keeps its extensions and reads its code"() {
        when:
        def decoded = codec.decode('{"errors":[{"message":"Bad","extensions":{"code":"BAD","n":1}},{"message":"Other","extensions":{"code":7}}]}'
                .getBytes(StandardCharsets.UTF_8), Argument.of(String))

        then:
        decoded.errors()[0].extensions() == [code: 'BAD', n: 1]
        decoded.errors()[0].code() == 'BAD'
        decoded.errors()[1].code() == null
        decoded.errorsWithCode('BAD')*.message() == ['Bad']
    }
}
