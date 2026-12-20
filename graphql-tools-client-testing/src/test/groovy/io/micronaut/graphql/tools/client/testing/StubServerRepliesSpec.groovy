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

import java.util.concurrent.CopyOnWriteArrayList

/** What each kind of reply puts on the wire. */
class StubServerRepliesSpec extends Specification {

    @Shared @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    def cleanup() {
        server.reset()
    }

    void "json is a 200 with the raw body and the JSON content type, also when the body is not valid JSON"() {
        given:
        server.replyWith(Reply.json(body))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == 200
        answer.header('content-type') == 'application/json'
        answer.body == body

        where:
        body << ['{"data":{"a":1}}', '{"data": ', 'plain text', '']
    }

    void "json with a status is a response of that status with the raw body and the JSON content type"() {
        given:
        server.replyWith(Reply.json(status, body))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == status
        answer.header('content-type') == 'application/json'
        answer.body == body

        where:
        status | body
        200    | '{"data":{"a":1}}'
        400    | '{"errors":[{"message":"bad"}]}'
        500    | '{"errors": '
        422    | ''
    }

    void "json with a status is checked like any response"() {
        expect:
        Reply.json(200, '{}') == Reply.json('{}')

        when:
        build.call()

        then:
        thrown(expected)

        where:
        build << [
                { Reply.json(199, '{}') },
                { Reply.json(600, '{}') },
                { Reply.json(204, '{}') },
                { Reply.json(304, '{}') },
                { Reply.json(200, null) },
        ]
        expected << [IllegalArgumentException] * 4 + [NullPointerException]
    }

    void "a reply to a HEAD request drops its body and keeps the status and the headers, without a warning of the JDK"() {
        given:
        server.replyWith(Reply.json(200, '{"data":{"a":1}}').withHeader('X-A', 'b'))
        def logger = java.util.logging.Logger.getLogger('com.sun.net.httpserver')
        def warnings = new CopyOnWriteArrayList<String>()
        def handler = new java.util.logging.Handler() {
            void publish(java.util.logging.LogRecord record) { warnings << record.message }
            void flush() { }
            void close() { }
        }
        logger.addHandler(handler)

        when:
        def answer = Wire.send('HEAD', server.endpoint)

        then:
        answer.status == 200
        answer.header('x-a') == 'b'
        answer.body == ''
        server.onlyRequest.method == 'HEAD'
        warnings == []

        cleanup:
        logger.removeHandler(handler)
    }

    void "a truncated reply to a HEAD request is a response without a body too"() {
        given:
        server.replyWith(Reply.truncated(Reply.json('{"data":{"a":1}}')))

        when:
        def answer = Wire.send('HEAD', server.endpoint)

        then:
        answer.status == 200
        answer.body == ''
    }

    void "data wraps the text in a data member and error escapes the message"() {
        expect:
        Reply.data('{"a":1}').body() == '{"data":{"a":1}}'
        Reply.error('He said "no"\n\\').body() == '{"errors":[{"message":"He said \\"no\\"\\n\\\\"}]}'
        Reply.data('{}').status() == 200
        Reply.error('x').status() == 200
    }

    void "status writes the status and an empty body for #status"() {
        given:
        server.replyWith(Reply.status(status))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == status
        answer.body == ''

        where:
        status << [200, 204, 304, 400, 401, 404, 429, 500, 502, 503, 599]
    }

    void "a status with a body is written with the body"() {
        given:
        server.replyWith(Reply.status(502).withContentType('text/html').withBody('<h1>Bad Gateway</h1>'))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == 502
        answer.header('content-type') == 'text/html'
        answer.body == '<h1>Bad Gateway</h1>'
    }

    void "withContentType replaces the content type and withHeader adds a line"() {
        when:
        def reply = Reply.json('{}').withContentType('application/graphql-response+json; charset=utf-8')
                .withHeader('X-Trace', 'one').withHeader('X-Trace', 'two')

        then:
        reply.headers().findAll { name, v -> name.equalsIgnoreCase('content-type') }.values()*.toList() == [['application/graphql-response+json; charset=utf-8']]
        reply.headers()['X-Trace'] == ['one', 'two']
        reply.status() == 200
        reply.withStatus(201).status() == 201
        reply.status() == 200
    }

    void "headers repeat as lines and Set-Cookie lines are written as given"() {
        given:
        server.replyWith(Reply.data('{}')
                .withCookie('sid=one; Path=/; Max-Age=60')
                .withCookie('lang=en; Expires=Wed, 21 Oct 2037 07:28:00 GMT; Path=/other')
                .withHeader('X-Trace', 'one').withHeader('X-Trace', 'two'))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.headers['set-cookie'] == ['sid=one; Path=/; Max-Age=60', 'lang=en; Expires=Wed, 21 Oct 2037 07:28:00 GMT; Path=/other']
        answer.headers['x-trace'] == ['one', 'two']
    }

    void "redirect writes the status and the Location"() {
        given:
        server.replyWith(Reply.redirect(302, '/elsewhere'))

        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == 302
        answer.header('location') == '/elsewhere'
        answer.body == ''
    }

    void "a status out of range is refused"() {
        when:
        Reply.status(status)

        then:
        thrown(IllegalArgumentException)

        where:
        status << [0, 99, 199, 600, -1]
    }

    void "replies are values: a refinement does not change the original"() {
        given:
        def base = Reply.status(200)

        when:
        def refined = base.withHeader('X-A', '1').withBody('x')

        then:
        base.headers().isEmpty()
        base.body() == ''
        refined.headers() == ['X-A': ['1']]
        refined.body() == 'x'
    }

    void "the headers of a reply are immutable"() {
        when:
        Reply.status(200).withHeader('A', 'b').headers()['C'] = ['d']

        then:
        thrown(UnsupportedOperationException)
    }

    void "a header name that the JDK server writes is normalised on the wire, and the client reads it in any case"() {
        given:
        server.replyWith(Reply.status(200).withHeader('X-MiXeD-Case', 'v').withHeader('set-cookie', 'a=1'))

        when:
        def raw = rawResponseHead()

        then: "the JDK server writes the names with a capital first letter and the rest in lower case"
        raw.contains('\r\nX-mixed-case: v\r\n')
        raw.contains('\r\nSet-cookie: a=1\r\n')

        and: "a client treats names as case-insensitive, and the kit lower-cases the names of recorded request headers"
        Wire.post(server.endpoint).header('X-MIXED-CASE') == 'v'
    }

    private String rawResponseHead() {
        new Socket(server.baseUri.host, server.port).withCloseable { socket ->
            socket.soTimeout = 10000
            socket.outputStream.write(('POST /graphql HTTP/1.1\r\nHost: localhost\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}').getBytes('US-ASCII'))
            socket.outputStream.flush()
            new String(socket.inputStream.readAllBytes(), 'ISO-8859-1')
        }
    }
}
