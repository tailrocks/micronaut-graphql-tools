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

import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.util.concurrent.TimeUnit

import static io.micronaut.graphql.tools.client.testing.RequestMatcher.header
import static io.micronaut.graphql.tools.client.testing.RequestMatcher.operation

/** How the rules choose a reply: the later rule wins, a sequence is used up in order, and nothing falls back silently. */
class StubServerStubbingSpec extends Specification {

    @Shared @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    def cleanup() {
        server.reset()
    }

    private static String body(String operation) {
        '{"query":"{ x }","operationName":"' + operation + '"}'
    }

    void "a request that no rule answers gets a loud 500 that names it, and is recorded"() {
        when:
        def answer = Wire.post(server.endpoint, body('GetOrder'))

        then:
        answer.status == 500
        answer.header('content-type').startsWith('text/plain')
        answer.body == 'no stub matched: POST /graphql GetOrder'
        server.onlyRequest.operationName == 'GetOrder'
    }

    void "the loud 500 names an anonymous operation"() {
        when:
        def answer = Wire.post(server.endpoint, '{"query":"{ x }"}')

        then:
        answer.status == 500
        answer.body == 'no stub matched: POST /graphql (anonymous)'
    }

    void "the later rule wins over the earlier one"() {
        given:
        server.replyWith(Reply.data('{"rule":"first"}'))
        server.replyWith(Reply.data('{"rule":"second"}'))

        expect:
        Wire.post(server.endpoint).body == '{"data":{"rule":"second"}}'
    }

    void "a specific rule added after a general one wins for its operation and the general one answers the rest"() {
        given:
        server.replyWith(Reply.data('{"who":"any"}'))
        server.on(operation('GetOrder')).thenData('{"who":"order"}')

        expect:
        Wire.post(server.endpoint, body('GetOrder')).body == '{"data":{"who":"order"}}'
        Wire.post(server.endpoint, body('Other')).body == '{"data":{"who":"any"}}'
    }

    void "start with a reply answers every request until the rules are reset"() {
        given:
        def other = GraphQLStubServer.start('/graphql', Reply.status(204))

        expect:
        Wire.post(other.endpoint).status == 204

        cleanup:
        other.close()
    }

    void "replies in order are handed out one for each matching request, then the rule is skipped and the request falls through"() {
        given:
        server.replyWith(Reply.data('{"rule":"fallback"}'))
        server.on(RequestMatcher.any()).thenReplyInOrder(Reply.status(503).withHeader('Retry-After', '0'), Reply.data('{"ok":true}'))

        when:
        def answers = (1..4).collect { Wire.post(server.endpoint) }

        then:
        answers*.status == [503, 200, 200, 200]
        answers[0].header('retry-after') == '0'
        answers[1].body == '{"data":{"ok":true}}'
        answers[2].body == '{"data":{"rule":"fallback"}}'
        answers[3].body == '{"data":{"rule":"fallback"}}'
    }

    void "replies in order with no earlier rule end in the loud 500 after the last reply"() {
        given:
        server.on(RequestMatcher.any()).thenReplyInOrder(Reply.status(503), Reply.status(200))

        expect:
        (1..3).collect { Wire.post(server.endpoint).status } == [503, 200, 500]
    }

    void "each of 50 replies in order goes to exactly one of 50 concurrent requests, and the 51st request gets the 500"() {
        given:
        def replies = (0..49).collect { Reply.json("{\"n\":$it}".toString()) }
        server.on(RequestMatcher.any()).thenReplyInOrder(replies.first(), *replies.tail())

        when:
        def answers = (1..50).collect { Wire.sendAsync('POST', server.endpoint) }*.get(30, TimeUnit.SECONDS)

        then:
        answers*.status.every { it == 200 }
        answers*.body.sort() == replies*.body().sort()
        Wire.post(server.endpoint).status == 500
    }

    void "matchers combine with and, or and not"() {
        given:
        server.on(operation('A').and(header('x-tenant', 'one'))).thenData('{"hit":"A-one"}')
        server.on(operation('B').or(operation('C'))).thenData('{"hit":"B-or-C"}')
        server.on(RequestMatcher.not(RequestMatcher.any().and { it.operationName != null })).thenData('{"hit":"anonymous"}')

        expect:
        Wire.post(server.endpoint, body('A'), ['X-Tenant': 'one']).body == '{"data":{"hit":"A-one"}}'
        Wire.post(server.endpoint, body('A'), ['X-Tenant': 'two']).status == 500
        Wire.post(server.endpoint, body('C')).body == '{"data":{"hit":"B-or-C"}}'
        Wire.post(server.endpoint, '{"query":"{ x }"}').body == '{"data":{"hit":"anonymous"}}'
    }

    void "path, method, header and variables matchers pick their requests"() {
        given:
        server.on(RequestMatcher.method('get')).thenData('{"m":"get"}')
        server.on(RequestMatcher.path('/graphql').and(RequestMatcher.method('POST')).and(RequestMatcher.variables('{"b":2,"a":[1,{"c":null}]}')))
                .thenData('{"m":"vars"}')

        expect:
        Wire.send('GET', server.endpoint).body == '{"data":{"m":"get"}}'
        Wire.post(server.endpoint, '{"variables":{"a":[1,{"c":null}],"b":2}}').body == '{"data":{"m":"vars"}}'
        Wire.post(server.endpoint, '{"variables":{"a":[1,{"c":null}],"b":3}}').status == 500
        Wire.post(server.endpoint, '{"query":"{ x }"}').status == 500
    }

    void "a variables matcher rejects text that is not JSON"() {
        when:
        RequestMatcher.variables('{"a":')

        then:
        thrown(IllegalArgumentException)
    }

    void "a reply function sees the recorded request and computes the reply"() {
        given:
        server.on(operation('Echo')).thenAnswer { request ->
            Reply.data('{"id":' + request.variables.get('id').stringValue.toInteger() * 2 + '}')
        }

        expect:
        Wire.post(server.endpoint, '{"operationName":"Echo","variables":{"id":"21"}}').body == '{"data":{"id":42}}'
    }

    void "a reply function that throws gets a 500 with its message, and so does a failed assertion"() {
        given:
        server.on(operation('Boom')).thenAnswer { throw new IllegalStateException('kaboom') }
        server.on(operation('Assert')).thenAnswer { assert false: 'wrong request' }

        when:
        def boom = Wire.post(server.endpoint, body('Boom'))
        def failed = Wire.post(server.endpoint, body('Assert'))

        then:
        boom.status == 500
        boom.body.contains('kaboom')
        boom.body.contains('IllegalStateException')
        failed.status == 500
        failed.body.contains('wrong request')
        server.requests.size() == 2
    }

    void "a reply function that throws an Error gets the same 500, and the request is recorded"() {
        given:
        server.on(operation('Link')).thenAnswer { throw new LinkageError('no such method') }
        server.on(operation('Overflow')).thenAnswer { throw new StackOverflowError() }

        when:
        def link = Wire.post(server.endpoint, body('Link'))
        def overflow = Wire.post(server.endpoint, body('Overflow'))

        then:
        link.status == 500
        link.body.startsWith('the reply function failed: ')
        link.body.contains('LinkageError')
        link.body.contains('no such method')
        overflow.status == 500
        overflow.body.contains('StackOverflowError')
        server.requests*.operationName == ['Link', 'Overflow']
    }

    void "a matcher that throws gets a loud 500 that names it, the request is recorded and the server keeps answering"() {
        given:
        server.on(RequestMatcher.any()).thenData('{"fallback":true}')
        server.on({ RecordedRequest request -> request.variables.isObject() } as RequestMatcher).thenData('{"never":true}')

        when:
        def failed = Wire.post(server.endpoint, '{"operationName":"NoVariables"}')

        then:
        failed.status == 500
        failed.body.startsWith('the matcher failed: ')
        failed.body.contains('NullPointerException')
        server.onlyRequest.operationName == 'NoVariables'

        when:
        def next = Wire.post(server.endpoint, '{"operationName":"WithVariables","variables":{"a":1}}')

        then:
        next.status == 200
        next.body == '{"data":{"never":true}}'
    }

    void "a matcher that throws an Error is reported the same way"() {
        given:
        server.on({ RecordedRequest request -> throw new AssertionError('unexpected shape') } as RequestMatcher).thenData('{}')

        when:
        def failed = Wire.post(server.endpoint)

        then:
        failed.status == 500
        failed.body.startsWith('the matcher failed: ')
        failed.body.contains('unexpected shape')
        server.requests.size() == 1
    }

    void "a variables matcher compares what a mapper of the builder parsed with its own text"() {
        given:
        def custom = GraphQLStubServer.builder().endpoint('/graphql').jsonMapper(io.micronaut.json.JsonMapper.createDefault()).build()
        custom.on(RequestMatcher.variables('{"b":[1,2],"a":9007199254740993}')).thenData('{"matched":true}')

        expect:
        Wire.post(custom.endpoint, '{"variables":{"a":9007199254740993,"b":[1,2]}}').body == '{"data":{"matched":true}}'

        cleanup:
        custom.close()
    }

    void "thenData wraps the JSON in a data member"() {
        given:
        server.on(RequestMatcher.any()).thenData('{"order":{"id":"1"}}')

        expect:
        Wire.post(server.endpoint).body == '{"data":{"order":{"id":"1"}}}'
    }

    void "reset removes the rules, so the next request is a loud 500 again"() {
        given:
        server.replyWith(Reply.data('{}'))
        assert Wire.post(server.endpoint).status == 200

        when:
        server.reset()

        then:
        Wire.post(server.endpoint).status == 500
    }
}
