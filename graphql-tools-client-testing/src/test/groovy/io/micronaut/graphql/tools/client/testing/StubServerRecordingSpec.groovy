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

import io.micronaut.json.tree.JsonNode
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What the server records about a request: the wire fields, the cookies and the parsed operation. */
class StubServerRecordingSpec extends Specification {

    @Shared @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    def setup() {
        server.replyWith(Reply.data('{}'))
    }

    def cleanup() {
        server.reset()
    }

    void "the wire fields of a request are recorded"() {
        when:
        Wire.post(URI.create(server.endpoint.toString() + '?a=1'), '{"query":"{ x }"}', ['X-Trace': 'abc', 'Content-Type': 'application/json'])
        def request = server.onlyRequest

        then:
        request.sequence == 0
        request.method == 'POST'
        request.path == '/graphql'
        request.rawQuery == 'a=1'
        request.body == '{"query":"{ x }"}'
        request.bodyBytes() == '{"query":"{ x }"}'.getBytes('UTF-8')
        request.header('x-trace') == 'abc'
        request.header('content-type') == 'application/json'
    }

    void "header names are recorded in lower case and looked up in any case, and a repeated header keeps every line"() {
        when:
        Wire.CLIENT.send(java.net.http.HttpRequest.newBuilder(server.endpoint)
                .header('X-Dup', 'a').header('x-dup', 'b').header('X-MiXeD-Case', 'v')
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString('{}')).build(), java.net.http.HttpResponse.BodyHandlers.discarding())
        def request = server.onlyRequest

        then:
        request.headers.keySet().every { it == it.toLowerCase() }
        request.headers['x-dup'] == ['a', 'b']
        request.headers('X-DUP') == ['a', 'b']
        request.header('X-DUP') == 'a'
        request.header('x-mixed-case') == 'v'
        request.header('X-Mixed-Case') == 'v'
        request.header('absent') == null
        request.headers('absent') == []
    }

    void "the recorded headers are immutable"() {
        given:
        Wire.post(server.endpoint)

        when:
        server.onlyRequest.headers['x'] = ['y']

        then:
        thrown(UnsupportedOperationException)
    }

    void "the Cookie header is parsed into cookies and the values are kept as sent"() {
        when:
        Wire.post(server.endpoint, '{}', ['Cookie': header])
        def request = server.onlyRequest

        then:
        request.cookies == expected.collect { new RecordedRequest.Cookie(it[0], it[1]) }
        request.cookie(expected[0][0]) == expected[0][1]

        where:
        header                         | expected
        'a=1; b=2'                     | [['a', '1'], ['b', '2']]
        'sid=abc123'                   | [['sid', 'abc123']]
        'q="x y"; plain=z'             | [['q', '"x y"'], ['plain', 'z']]
        'token=a=b=c; other=1'         | [['token', 'a=b=c'], ['other', '1']]
        'a=1;b=2'                      | [['a', '1'], ['b', '2']]
    }

    void "a request without a Cookie header has no cookies"() {
        when:
        Wire.post(server.endpoint)

        then:
        server.onlyRequest.cookies == []
        server.onlyRequest.cookie('sid') == null
    }

    void "the first of two cookies with the same name is the one that cookie() returns"() {
        when:
        Wire.post(server.endpoint, '{}', ['Cookie': 'a=1; a=2'])

        then:
        server.onlyRequest.cookie('a') == '1'
        server.onlyRequest.cookies.size() == 2
    }

    void "the operation name, query, variables and extensions of a GraphQL body are parsed"() {
        when:
        Wire.post(server.endpoint, '{"query":"query GetOrder($id: ID!) { order(id: $id) { id } }","operationName":"GetOrder","variables":{"id":"1","n":[1,2]},"extensions":{"persistedQuery":{"version":1}}}')
        def request = server.onlyRequest

        then:
        request.operationName == 'GetOrder'
        request.query == 'query GetOrder($id: ID!) { order(id: $id) { id } }'
        request.variables.isObject()
        request.variables.get('id').stringValue == '1'
        request.variables.get('n').size() == 2
        request.extensions.get('persistedQuery').get('version').intValue == 1
    }

    void "an anonymous operation has a null operation name, and an absent member is null"() {
        when:
        Wire.post(server.endpoint, '{"query":"{ x }"}')
        def request = server.onlyRequest

        then:
        request.operationName == null
        request.query == '{ x }'
        request.variables == null
        request.extensions == null
    }

    void "an explicit null variables member is a JSON null node and differs from an absent one"() {
        when:
        Wire.post(server.endpoint, '{"query":"{ x }","variables":null,"operationName":null}')
        def request = server.onlyRequest

        then:
        request.variables != null
        request.variables.isNull()
        request.operationName == null
    }

    void "a number in the variables keeps its exact value"() {
        when:
        Wire.post(server.endpoint, '{"query":"{ x }","variables":{"id":9007199254740993}}')
        def request = server.onlyRequest

        then:
        request.variables.get('id').bigIntegerValue == 9007199254740993G
        RequestMatcher.variables('{"id":9007199254740993}').matches(request)
        !RequestMatcher.variables('{"id":9007199254740992}').matches(request)
    }

    void "a body that is not a JSON object is kept raw and its parsed members are null"() {
        when:
        Wire.post(server.endpoint, body, ['Content-Type': type])
        def request = server.onlyRequest

        then:
        request.body == body
        request.operationName == null
        request.query == null
        request.variables == null
        request.extensions == null

        where:
        body                                                             | type
        '{"query": '                                                     | 'application/json'
        'not json at all'                                                | 'text/plain'
        '[{"query":"{ a }"},{"query":"{ b }"}]'                          | 'application/json'
        '--b\r\nContent-Disposition: form-data; name="operations"\r\n\r\n{}\r\n--b--' | 'multipart/form-data; boundary=b'
        ''                                                               | 'application/json'
        '"just a string"'                                                | 'application/json'
    }

    void "bodyJson is the whole body as a tree, and the four members are views of it"() {
        when:
        Wire.post(server.endpoint, '{"query":"{ x }","operationName":"Op","variables":{"id":"1"},"extensions":{"a":1},"other":[true,null]}')
        def request = server.onlyRequest

        then:
        request.bodyJson.isObject()
        request.bodyJson.size() == 5
        request.bodyJson.get('other').size() == 2
        request.bodyJson.get('variables') == request.variables
        request.bodyJson.get('extensions') == request.extensions
        request.bodyJson.get('operationName').stringValue == request.operationName
    }

    void "bodyJson also holds a body that is not an object, such as a batch, and is null for a body that is not JSON, text after the value included"() {
        when:
        Wire.post(server.endpoint, body, ['Content-Type': type])
        def request = server.onlyRequest

        then:
        (request.bodyJson == null) == !json
        json == null || request.bodyJson.isArray() == (json == 'array')
        request.operationName == null

        where:
        body                                                                          | type                                   | json
        '[{"query":"{ a }"},{"query":"{ b }"}]'                                       | 'application/json'                     | 'array'
        '"just a string"'                                                             | 'application/json'                     | 'string'
        '{"query": '                                                                  | 'application/json'                     | null
        'not json at all'                                                             | 'text/plain'                           | null
        '{"query":"{ a }"}{"query":"{ a }"}'                                          | 'application/json'                     | null
        '{"query":"{ a }"} xyz'                                                       | 'application/json'                     | null
        '[1,2] ]'                                                                     | 'application/json'                     | null
        ''                                                                            | 'application/json'                     | null
        '--b\r\nContent-Disposition: form-data; name="operations"\r\n\r\n{}\r\n--b--' | 'multipart/form-data; boundary=b'      | null
    }

    void "bodyJson keeps the exact value of a number"() {
        when:
        Wire.post(server.endpoint, '{"variables":{"id":9007199254740993}}')
        def request = server.onlyRequest

        then:
        request.bodyJson.get('variables').get('id').bigIntegerValue == 9007199254740993G
    }

    void "a member of another type than the specification gives is read as absent"() {
        when:
        Wire.post(server.endpoint, '{"query":5,"operationName":{"a":1}}')
        def request = server.onlyRequest

        then:
        request.query == null
        request.operationName == null
    }

    void "a UTF-8 body round-trips"() {
        when:
        Wire.post(server.endpoint, '{"query":"{ x(name: \\"Zoë ✓\\") }"}')

        then:
        server.onlyRequest.query == '{ x(name: "Zoë ✓") }'
        new String(server.onlyRequest.bodyBytes(), 'UTF-8') == server.onlyRequest.body
    }

    void "a body that is not UTF-8 is kept byte for byte, and the text view decodes it apart"() {
        given:
        byte[] sent = [0x7b, (byte) 0xff, (byte) 0xfe, 0x00, (byte) 0x80, (byte) 0xc3, 0x28, 0x7d] as byte[]

        when:
        Wire.postBytes(server.endpoint, sent)
        def request = server.onlyRequest

        then:
        request.bodyBytes() == sent
        request.body.contains('\ufffd')
        request.body != new String(sent, 'ISO-8859-1')
        request.operationName == null
    }

    void "a body that starts with a byte order mark is recorded as sent, and is not JSON for the parsed members"() {
        given:
        byte[] sent = ('\ufeff' + json).getBytes('UTF-8')

        when:
        Wire.postBytes(server.endpoint, sent)
        def request = server.onlyRequest

        then:
        request.bodyBytes() == sent
        request.bodyJson() == null
        request.operationName == null
        request.query == null
        request.variables == null

        where:
        json << ['{"query":"{ x }","operationName":"X","variables":{"a":1}}', '1', '"text"', 'true', 'null', '[1]']
    }

    void "the bytes of a recorded body cannot be changed through the record"() {
        given:
        Wire.post(server.endpoint, '{"query":"{ x }"}')
        def request = server.onlyRequest

        when:
        request.bodyBytes()[0] = 0

        then:
        request.bodyBytes() == '{"query":"{ x }"}'.getBytes('UTF-8')
    }

    void "a request is recorded when it arrives, while its reply is still blocked, and awaitRequests returns then"() {
        given:
        def release = new CountDownLatch(1)
        server.on(RequestMatcher.any()).thenAnswer { request -> release.await(30, TimeUnit.SECONDS); Reply.data('{"late":true}') }

        when:
        def pending = Wire.sendAsync('POST', server.endpoint)
        def arrived = server.awaitRequests(1, Duration.ofSeconds(10))

        then:
        arrived.size() == 1
        server.requests.size() == 1
        !pending.done

        when:
        release.countDown()

        then:
        pending.get(10, TimeUnit.SECONDS).body == '{"data":{"late":true}}'
    }

    void "awaitRequests fails with a list of what arrived when the time runs out"() {
        given:
        Wire.post(server.endpoint)

        when:
        server.awaitRequests(2, Duration.ofMillis(200))

        then:
        def error = thrown(AssertionError)
        error.message.contains('2')
        error.message.contains('POST /graphql')
    }

    void "awaitRequests with a duration too long for nanoseconds waits as long as it takes and does not overflow"() {
        given:
        Thread.start { sleep(200); Wire.post(server.endpoint) }

        when:
        def arrived = server.awaitRequests(1, timeout)

        then:
        arrived.size() == 1

        where:
        timeout << [Duration.ofSeconds(Long.MAX_VALUE), Duration.ofDays(365 * 1000), Duration.ofSeconds(Long.MAX_VALUE, 999_999_999)]
    }

    void "awaitRequests with a negative duration fails at once, also when it is too long for nanoseconds"() {
        when:
        server.awaitRequests(1, timeout)

        then:
        def error = thrown(AssertionError)
        error.message.contains('1 request')

        where:
        timeout << [Duration.ofSeconds(-1), Duration.ofSeconds(Long.MIN_VALUE)]
    }

    void "two requests with the same content are equal, with the same hash code, whatever the identity of their byte arrays"() {
        given:
        def one = request('{"query":"{ x }"}'.getBytes('UTF-8'))
        def two = request('{"query":"{ x }"}'.getBytes('UTF-8'))
        def other = request('{"query":"{ y }"}'.getBytes('UTF-8'))

        expect:
        !one.bodyBytes().is(two.bodyBytes())
        one == two
        one.hashCode() == two.hashCode()
        [one, two, other] as Set == [one, other] as Set
        one != other
        one != null
        one != 'a request'
    }

    void "two requests that differ in any component are not equal"() {
        given:
        def base = request('abc'.getBytes('UTF-8'))

        expect:
        base != request('abd'.getBytes('UTF-8'))
        base != new RecordedRequest(1, 'POST', '/graphql', null, [:], [], 'abc', 'abc'.getBytes('UTF-8'), null, null, null, null, null)
        base != new RecordedRequest(0, 'GET', '/graphql', null, [:], [], 'abc', 'abc'.getBytes('UTF-8'), null, null, null, null, null)
        base != new RecordedRequest(0, 'POST', '/graphql', 'a=1', [:], [], 'abc', 'abc'.getBytes('UTF-8'), null, null, null, null, null)
        base != new RecordedRequest(0, 'POST', '/graphql', null, ['x': ['1']], [], 'abc', 'abc'.getBytes('UTF-8'), null, null, null, null, null)
        base != new RecordedRequest(0, 'POST', '/graphql', null, [:], [], 'abc', 'abc'.getBytes('UTF-8'), null, 'Op', null, null, null)
        base != new RecordedRequest(0, 'POST', '/graphql', null, [:], [], 'abc', 'abc'.getBytes('UTF-8'), JsonNode.nullNode(), null, null, null, null)
    }

    void "toString shows the length of the body bytes, not an array identity"() {
        given:
        def request = new RecordedRequest(3, 'POST', '/graphql', 'a=1', ['x-a': ['1']], [], '{"query":"{ x }"}',
                '{"query":"{ x }"}'.getBytes('UTF-8'), null, 'Op', '{ x }', null, null)

        expect:
        request.toString().contains('bodyBytes=[17 bytes]')
        !request.toString().contains('[B@')
        request.toString().startsWith('RecordedRequest[sequence=3, method=POST, path=/graphql, rawQuery=a=1, ')
        request.toString().contains('operationName=Op')
        request.toString().contains('headers={x-a=[1]}')
    }

    private static RecordedRequest request(byte[] bytes) {
        new RecordedRequest(0, 'POST', '/graphql', null, [:], [], new String(bytes, 'UTF-8'), bytes, null, null, null, null, null)
    }

    void "getOnlyRequest fails with a list when there are none or several"() {
        when:
        server.onlyRequest

        then:
        def none = thrown(AssertionError)
        none.message.contains('no request')

        when:
        Wire.post(server.endpoint)
        Wire.post(server.endpoint)
        server.onlyRequest

        then:
        def two = thrown(AssertionError)
        two.message.contains('2 requests')
        two.message.contains('#0 POST /graphql GetOrder')
        two.message.contains('#1 POST /graphql GetOrder')
    }

    void "getRequests is an immutable snapshot in arrival order"() {
        given:
        Wire.post(server.endpoint)
        def snapshot = server.requests

        when:
        Wire.post(server.endpoint)

        then:
        snapshot.size() == 1
        server.requests.size() == 2
        server.requests*.sequence == [0, 1]

        when:
        snapshot.clear()

        then:
        thrown(UnsupportedOperationException)
    }

    void "requestsTo returns the requests of one exact path, the 404 ones too"() {
        given:
        Wire.post(server.endpoint)
        Wire.post(URI.create(server.baseUri.toString() + '/other'))
        Wire.post(server.endpoint)

        expect:
        server.requestsTo('/graphql')*.sequence == [0, 2]
        server.requestsTo('/other')*.sequence == [1]
        server.requestsTo('/none') == []
    }

    void "the sequence is dense and unique under 200 concurrent requests"() {
        when:
        def sent = (1..200).collect { Wire.sendAsync('POST', server.endpoint) }
        sent*.get(30, TimeUnit.SECONDS)

        then:
        server.requests*.sequence.sort() == (0..199).toList()
        server.requests.size() == 200
    }

    void "every request sent is recorded once over mixed paths and methods"() {
        given:
        def random = new Random(20260101L)
        def methods = ['GET', 'POST', 'PUT', 'DELETE']
        def paths = ['/graphql', '/graphql/', '/other', '/a/b/c', '/graphql%2F']
        def sent = []

        when:
        150.times {
            def method = methods[random.nextInt(methods.size())]
            def path = paths[random.nextInt(paths.size())]
            Wire.send(method, URI.create(server.baseUri.toString() + path), method == 'POST' ? '{}' : '')
            sent << "$method $path".toString()
        }

        then:
        server.requests.collect { "${it.method} ${it.path}".toString() } == sent
        server.requests*.sequence == (0..149).toList()
    }

    void "reset clears the recorded requests and restarts the sequence"() {
        given:
        Wire.post(server.endpoint)
        Wire.post(server.endpoint)

        when:
        server.reset()
        server.replyWith(Reply.data('{}'))
        Wire.post(server.endpoint)

        then:
        server.requests.size() == 1
        server.onlyRequest.sequence == 0
    }
}
