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
package io.micronaut.graphql.tools.client.testing

import io.micronaut.graphql.tools.client.GraphQLHttpClient
import io.micronaut.json.JsonMapper
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import static io.micronaut.graphql.tools.client.testing.WireAssertions.assertBody
import static io.micronaut.graphql.tools.client.testing.WireAssertions.assertExtensions
import static io.micronaut.graphql.tools.client.testing.WireAssertions.assertOperationName
import static io.micronaut.graphql.tools.client.testing.WireAssertions.assertVariables

/** The wire assertions compare JSON by value, and a failure names each path that differs. */
class WireAssertionsSpec extends Specification {

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client')
    @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql', Reply.data('{}'))
    @AutoCleanup GraphQLHttpClient.Managed client = GraphQLHttpClient.builder().endpoint(server.endpoint).objectMapper(mapper).build()

    private RecordedRequest send(TestOperation operation) {
        client.executeBlocking(operation)
        server.onlyRequest
    }

    private RecordedRequest post(String body) {
        Wire.post(server.endpoint, body)
        server.onlyRequest
    }

    private static String failureOf(Closure assertion) {
        try {
            assertion.call()
        } catch (AssertionError e) {
            return e.message
        }
        throw new IllegalStateException('the assertion did not fail')
    }

    private static String mistakeOf(Closure assertion) {
        try {
            assertion.call()
        } catch (IllegalArgumentException e) {
            return e.message
        }
        throw new IllegalStateException('the assertion did not fail as a mistake of the test')
    }

    void "a request that the real client sent passes on its name, variables and whole body"() {
        given:
        def operation = new TestOperation('GetOrder', [id: '1'])

        when:
        def request = send(operation)

        then:
        assertOperationName(request, 'GetOrder')
        assertVariables(request, '{"id":"1"}')
        assertBody(request, new String(operation.encodeRequest(mapper), 'UTF-8'))
        assertBody(request, '{"operationName":"GetOrder","variables":{"id":"1"},"query":"query GetOrder($id: ID) { order(id: $id) { id } }"}')
    }

    void "the order of the members of an object does not matter, the order of an array does"() {
        given:
        def request = post('{"query":"{ x }","variables":{"b":{"d":1,"c":[1,2]},"a":2}}')

        expect:
        assertVariables(request, '{"a":2,"b":{"c":[1,2],"d":1}}')

        when:
        assertVariables(request, '{"a":2,"b":{"c":[2,1],"d":1}}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.variables.b.c[0]')
        failure.message.contains('$.variables.b.c[1]')
    }

    void "a failure names each path that differs, with what was expected and what it was"() {
        given:
        def request = post('{"query":"{ x }","operationName":"A","variables":{"id":"2","tags":["a","b"],"keep":true}}')

        when:
        def message = failureOf {
            assertBody(request, '{"query":"{ x }","operationName":"B","variables":{"id":"1","tags":["a","c"],"keep":true}}')
        }

        then:
        message.contains('3 paths')
        message.contains('$.operationName: expected "B" but was "A"')
        message.contains('$.variables.id: expected "1" but was "2"')
        message.contains('$.variables.tags[1]: expected "c" but was "b"')
        !message.contains('$.query')
        !message.contains('$.variables.keep')
    }

    void "a failure prints the expected and the actual JSON"() {
        given:
        def request = post('{"query":"{ x }","variables":{"id":"2"}}')

        when:
        def message = failureOf { assertBody(request, '{"query":"{ x }","variables":{"id":"1"}}') }

        then:
        message.contains('1 path')
        message.contains('expected: {"query":"{ x }","variables":{"id":"1"}}')
        message.contains('actual:   {"query":"{ x }","variables":{"id":"2"}}')
    }

    void "a member that is missing and a member that is extra are two differences with their paths"() {
        given:
        def request = post('{"query":"{ x }","variables":{"id":"1","extra":{"a":1}}}')

        when:
        def message = failureOf { assertBody(request, '{"query":"{ x }","operationName":"GetOrder","variables":{"id":"1"}}') }

        then:
        message.contains('2 paths')
        message.contains('$.operationName: missing, expected "GetOrder"')
        message.contains('$.variables.extra: unexpected, was {"a":1}')
    }

    void "an array with an element too few or too many names the index"() {
        given:
        def request = post('{"variables":{"ids":[1,2,3]}}')

        when:
        def message = failureOf { assertVariables(request, '{"ids":[1,2]}') }

        then:
        message.contains('$.variables.ids[2]: unexpected, was 3')

        when:
        message = failureOf { assertVariables(request, '{"ids":[1,2,3,4]}') }

        then:
        message.contains('$.variables.ids[3]: missing, expected 4')
    }

    void "a member name that is not a plain identifier is written in brackets"() {
        given:
        def request = post('{"variables":{"first name":"a","a.b":"c"}}')

        when:
        def message = failureOf { assertVariables(request, '{"first name":"x","a.b":"y"}') }

        then:
        message.contains("\$.variables['first name']: expected \"x\" but was \"a\"")
        message.contains("\$.variables['a.b']: expected \"y\" but was \"c\"")
    }

    void "a number keeps its exact value, so a long that a double cannot hold is not equal to its neighbour"() {
        given:
        def request = post('{"variables":{"id":9007199254740993}}')

        expect:
        assertVariables(request, '{"id":9007199254740993}')

        when:
        assertVariables(request, '{"id":9007199254740992}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.variables.id: expected 9007199254740992 but was 9007199254740993')
    }

    void "numbers are compared by numeric value, so 1 and 1.0 are the same number, and an integer of any size stays exact"() {
        given:
        def request = post('{"variables":{"a":1,"b":2.0,"c":123456789012345678901234567890}}')

        expect:
        assertVariables(request, '{"a":1.0,"b":2,"c":123456789012345678901234567890}')

        when:
        assertVariables(request, '{"a":1,"b":2,"c":123456789012345678901234567891}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('1 path')
        failure.message.contains('$.variables.c: expected 123456789012345678901234567891 but was 123456789012345678901234567890')
    }

    void "a fractional number is read as a double, so a difference beyond the precision of a double is not seen"() {
        given:
        def request = post('{"variables":{"price":0.1000000000000000055511151231257827}}')

        expect:
        assertVariables(request, '{"price":0.1}')
    }

    void "a number in a failure is written as the parsed node renders it"() {
        given:
        def request = post('{"variables":{"price":1.50}}')

        when:
        def message = failureOf { assertVariables(request, '{"price":2}') }

        then:
        message.contains('$.variables.price: expected 2 but was 1.5')
    }

    void "a body with text after the JSON value is not JSON, so the whole-body assertion fails and bodyJson is null"() {
        given:
        def request = post(body)

        expect:
        request.bodyJson == null
        request.variables == null

        when:
        assertBody(request, '{"query":"{ x }"}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('is not JSON')
        failure.message.contains(body)

        where:
        body << ['{"query":"{ x }"}{"query":"{ x }"}', '{"query":"{ x }"} xyz', '[1,2] ]']
    }

    void "expected text with text after the JSON value is a mistake of the test, as text that is not JSON is"() {
        given:
        def request = post('{"query":"{ x }","variables":{"a":1}}')
        def operation = new TestOperation('GetOrder', [id: '1'])

        expect:
        [mistakeOf { assertBody(request, text) },
         mistakeOf { assertVariables(request, text) },
         mistakeOf { assertExtensions(request, text) },
         mistakeOf { assertBody(operation, mapper, text) },
         mistakeOf { assertVariables(operation, mapper, text) }].every { it.contains('not valid JSON') && it.contains(text) }

        where:
        text << ['{"a":1} xyz', '{"a":1}{"b":2}', '[1,2] ]', '1],[2', '{"a":1}],[{"b":2}', '{"a":1},', '1 2']
    }

    void "expected text that starts with a byte order mark is a mistake of the test, and the message says so"() {
        given:
        def request = post('{"query":"{ x }","variables":{"a":1}}')
        def operation = new TestOperation('GetOrder', [id: '1'])
        def text = '\ufeff{"a":1}'

        expect:
        [mistakeOf { assertBody(request, text) },
         mistakeOf { assertVariables(request, text) },
         mistakeOf { assertExtensions(request, text) },
         mistakeOf { assertBody(operation, mapper, text) },
         mistakeOf { assertVariables(operation, mapper, text) }].every {
            it == 'the expected text is not valid JSON: a byte order mark is not allowed in JSON text'
        }
    }

    void "a request body that starts with a byte order mark is not JSON, so every member is absent and a whole-body assertion fails"() {
        given:
        def request = post('\ufeff{"query":"{ x }","variables":{"a":1}}')

        expect:
        request.bodyJson() == null
        request.variables == null
        failureOf { assertBody(request, '{"query":"{ x }","variables":{"a":1}}') }.contains('is not JSON')
        failureOf { assertVariables(request, '{"a":1}') }.contains('$.variables: missing, expected {"a":1}')
    }

    void "a scalar body that starts with a byte order mark is not JSON either"() {
        given:
        def request = post('\ufeff1')

        expect:
        request.bodyJson() == null
        failureOf { assertBody(request, '1') }.contains('is not JSON')
    }

    void "a number that does not fit a double is read as infinity and is reported as a difference, never as an exception"() {
        given:
        def request = post("{\"variables\":{\"n\":${sent}}}")

        when:
        assertVariables(request, "{\"n\":${expected}}")

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.variables.n: expected')

        where:
        sent    | expected
        '1e999' | '1'
        '1'     | '1e999'
        '1e999' | '-1e999'
        '-1e999' | '1e999'
        '1e999' | '"Infinity"'
        '1e999' | '9007199254740993'
    }

    void "the same infinity on both sides is equal"() {
        given:
        def request = post('{"variables":{"n":1e999,"m":-1e999}}')

        expect:
        assertVariables(request, '{"n":1e999,"m":-1e999}')
        assertBody(request, '{"variables":{"n":1e999,"m":-1e999}}')
    }

    void "a member that the body sends twice is read once with its last value, so the assertions cannot see the duplicate"() {
        given:
        def request = post('{"query":"{ x }","variables":{"a":1},"variables":{"a":2}}')

        expect:
        assertVariables(request, '{"a":2}')
        assertBody(request, '{"query":"{ x }","variables":{"a":2}}')
        failureOf { assertVariables(request, '{"a":1}') }.contains('$.variables.a: expected 1 but was 2')
    }

    void "an extra key that the client sent fails a whole-body assertion, which is how to check that nothing else was sent"() {
        given:
        def request = post('{"query":"{ x }","variables":{"id":"1"},"extensions":{"trace":"t"}}')

        when:
        assertBody(request, '{"query":"{ x }","variables":{"id":"1"}}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.extensions: unexpected, was {"trace":"t"}')
    }

    void "null as the expected text means that the member is absent, and an explicit JSON null is another thing"() {
        given:
        def absent = post('{"query":"{ x }"}')

        expect:
        assertVariables(absent, null)
        assertExtensions(absent, null)
        assertOperationName(absent, null)

        when:
        assertVariables(absent, 'null')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.variables: missing, expected null')

        when:
        server.reset()
        server.replyWith(Reply.data('{}'))
        def explicit = post('{"query":"{ x }","variables":null}')
        assertVariables(explicit, 'null')
        assertVariables(explicit, null)

        then:
        def second = thrown(AssertionError)
        second.message.contains('$.variables: unexpected, was null')
    }

    void "extensions and the operation name are compared like the variables"() {
        given:
        def request = post('{"operationName":"GetOrder","extensions":{"persistedQuery":{"version":1,"sha256Hash":"ab"}}}')

        expect:
        assertOperationName(request, 'GetOrder')
        assertExtensions(request, '{"persistedQuery":{"sha256Hash":"ab","version":1}}')

        when:
        assertExtensions(request, '{"persistedQuery":{"sha256Hash":"cd","version":1}}')

        then:
        thrown(AssertionError)

        when:
        assertOperationName(request, 'Other')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.operationName: expected "Other" but was "GetOrder"')
    }

    void "a body that is not JSON fails a whole-body assertion and shows the text, and has no members"() {
        given:
        def request = post('not json at all')

        when:
        assertBody(request, '{}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('is not JSON')
        failure.message.contains('not json at all')

        expect:
        assertVariables(request, null)
        assertOperationName(request, null)
    }

    void "a batch body is an array, and its paths start with an index"() {
        given:
        def request = post('[{"query":"{ a }"},{"query":"{ b }"}]')

        expect:
        assertBody(request, '[{"query":"{ a }"},{"query":"{ b }"}]')

        when:
        assertBody(request, '[{"query":"{ a }"},{"query":"{ c }"}]')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$[1].query: expected "{ c }" but was "{ b }"')
    }

    void "expected text that is not JSON is a mistake of the test and not an assertion failure"() {
        given:
        def request = post('{"query":"{ x }"}')

        when:
        assertBody(request, '{"query": ')

        then:
        def failure = thrown(IllegalArgumentException)
        failure.message.contains('not valid JSON')
    }

    void "an operation that a descriptor encodes is compared by name, variables, extensions and body"() {
        given:
        def operation = new TestOperation('GetOrder', [id: '1', tags: ['a']])

        expect:
        assertOperationName(operation, mapper, 'GetOrder')
        assertVariables(operation, mapper, '{"tags":["a"],"id":"1"}')
        assertExtensions(operation, mapper, null)
        assertBody(operation, mapper, '{"query":"query GetOrder($id: ID) { order(id: $id) { id } }","operationName":"GetOrder","variables":{"id":"1","tags":["a"]}}')
    }

    void "a failure on an encoded request names the operation and the paths"() {
        given:
        def operation = new TestOperation('GetOrder', [id: '1'])

        when:
        def message = failureOf { assertVariables(operation, mapper, '{"id":"2","other":1}') }

        then:
        message.contains('GetOrder')
        message.contains('$.variables.id: expected "2" but was "1"')
        message.contains('$.variables.other: missing, expected 1')
    }

    void "a descriptor that writes extensions has them compared"() {
        given:
        def operation = new TestOperation('GetOrder', [id: '1']) {
            @Override
            byte[] encodeRequest(JsonMapper jsonMapper) {
                '{"query":"{ x }","operationName":"GetOrder","variables":{"id":"1"},"extensions":{"persistedQuery":{"version":1}}}'.getBytes('UTF-8')
            }
        }

        expect:
        assertExtensions(operation, mapper, '{"persistedQuery":{"version":1}}')

        when:
        assertBody(operation, mapper, '{"query":"{ x }","operationName":"GetOrder","variables":{"id":"1"}}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('$.extensions: unexpected')
    }

    void "a descriptor that writes something that is not JSON fails with its text"() {
        given:
        def operation = new TestOperation('GetOrder') {
            @Override
            byte[] encodeRequest(JsonMapper jsonMapper) { 'not json'.getBytes('UTF-8') }
        }

        when:
        assertBody(operation, mapper, '{}')

        then:
        def failure = thrown(AssertionError)
        failure.message.contains('is not JSON')
        failure.message.contains('not json')
    }

    void "the request of the real client equals what its descriptor encodes"() {
        given:
        def operation = new TestOperation('GetOrder', [id: '1'])
        def request = send(operation)

        expect:
        assertBody(request, new String(operation.encodeRequest(mapper), 'UTF-8'))
        assertVariables(request, '{"id":"1"}')
    }
}
