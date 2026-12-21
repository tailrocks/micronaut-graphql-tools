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

import spock.lang.Specification

import java.time.Duration

/** A reply that the server could not write is a mistake of the test: it fails at the call site that built it. */
class ReplyValidationSpec extends Specification {

    void "a header with a line break in its #part is rejected where it is added"() {
        when:
        Reply.data('{}').withHeader(name, value)

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains('CR or LF')

        where:
        part    | name           | value
        'value' | 'X-A'          | 'a\r\nX-B: b'
        'value' | 'X-A'          | 'a\nb'
        'value' | 'X-A'          | 'a\rb'
        'name'  | 'X-A\r\nX-B'   | 'b'
        'name'  | 'X-A\n'        | 'b'
    }

    void "a header line break is rejected by the constructor, the cookie and the content type too"() {
        when:
        build.call()

        then:
        thrown(IllegalArgumentException)

        where:
        build << [
                { new Reply.Response(200, ['X-A': ['a\r\nX-B: b']], '') },
                { new Reply.Response(200, ['X-A\r\nX-B': ['b']], '') },
                { Reply.data('{}').withCookie('sid=1\r\nX-B: b') },
                { Reply.data('{}').withContentType('text/plain\r\nX-B: b') },
                { Reply.redirect(302, '/a\r\nX-B: b') },
        ]
    }

    void "a header name that is not an HTTP token is rejected where it is built, whatever way it comes in"() {
        when:
        build.call()

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains('HTTP token')

        where:
        build << [
                { Reply.data('{}').withHeader('X:Bad', 'a') },
                { Reply.data('{}').withHeader('', 'a') },
                { Reply.data('{}').withHeader('X Bad', 'a') },
                { Reply.data('{}').withHeader('X-Caf\u00e9', 'a') },
                { Reply.data('{}').withHeader('X-\u4e2d', 'a') },
                { Reply.data('{}').withHeader('X(Bad)', 'a') },
                { Reply.data('{}').withHeader('X/Bad', 'a') },
                { Reply.data('{}').withHeader('X"Bad', 'a') },
                { Reply.data('{}').withHeader('X\tBad', 'a') },
                { Reply.data('{}').withHeader('X\u007fBad', 'a') },
                { new Reply.Response(200, ['X:Bad': ['a']], '') },
                { new Reply.Response(200, ['': ['a']], '') },
                { Reply.redirect(302, '/a').withHeader('Bad Name', 'b') },
        ]
    }

    void "every character that RFC 9110 allows in a header name is accepted"() {
        given:
        def name = "!#\$%&'*+-.^_`|~0123456789abcxyzABCXYZ"

        expect:
        Reply.data('{}').withHeader(name, 'a').headers()[name] == ['a']
    }

    void "a null header name, value or map is a null pointer failure"() {
        when:
        build.call()

        then:
        thrown(NullPointerException)

        where:
        build << [
                { Reply.data('{}').withHeader(null, 'a') },
                { Reply.data('{}').withHeader('X-A', null) },
                { new Reply.Response(200, null, '') },
                { new Reply.Response(200, ['X-A': null], '') },
                { new Reply.Response(200, ['X-A': ['a', null]], '') },
                { new Reply.Response(200, [(null): ['a']], '') },
                { Reply.data('{}').withContentType(null) },
                { Reply.data(null) },
                { Reply.json(null) },
        ]
    }

    void "a header whose characters are legal is accepted, also an odd one"() {
        expect:
        Reply.data('{}').withHeader('X-A', 'a, b; c="d"').headers()['X-A'] == ['a, b; c="d"']
        Reply.data('{}').withHeader('X-A', '').headers()['X-A'] == ['']
    }

    void "a delayed reply needs a pause and a reply to send, and the pause is not negative"() {
        when:
        build.call()

        then:
        thrown(expected)

        where:
        build << [
                { Reply.delayed(null, Reply.data('{}')) },
                { Reply.delayed(Duration.ZERO, null) },
                { new Reply.Delayed(null, Reply.data('{}')) },
                { new Reply.Delayed(Duration.ZERO, null) },
                { Reply.data('{}').after(null) },
                { Reply.delayed(Duration.ofMillis(-1), Reply.data('{}')) },
                { new Reply.Delayed(Duration.ofSeconds(-1), Reply.data('{}')) },
        ]
        expected << [NullPointerException] * 5 + [IllegalArgumentException] * 2
    }

    void "a zero or positive pause is accepted"() {
        expect:
        Reply.delayed(Duration.ZERO, Reply.data('{}')).delay() == Duration.ZERO
        Reply.data('{}').after(Duration.ofDays(1)).delay() == Duration.ofDays(1)
    }

    void "a truncated reply needs a response of at least two bytes of body, also when built directly"() {
        when:
        build.call()

        then:
        thrown(expected)

        where:
        build << [
                { Reply.truncated(null) },
                { new Reply.Truncated(null) },
                { new Reply.Truncated(Reply.status(200)) },
                { Reply.truncated(Reply.json('x')) },
        ]
        expected << [NullPointerException, NullPointerException, IllegalArgumentException, IllegalArgumentException]
    }

    void "a #status response with a body is rejected, because such a response has none"() {
        when:
        build.call()

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains(String.valueOf(status))

        where:
        build << [
                { new Reply.Response(204, [:], 'x') },
                { new Reply.Response(304, [:], 'x') },
                { Reply.status(204).withBody('x') },
                { Reply.json('{}').withStatus(304) },
                { Reply.redirect(204, '/x').withBody('x') },
        ]
        status << [204, 304, 204, 304, 204]
    }

    void "a #status response with an empty body is accepted, and so is a body on any other status"() {
        expect:
        Reply.status(status).body() == ''
        Reply.status(status).withHeader('ETag', '"a"').status() == status
        Reply.json('{}').withStatus(205).body() == '{}'
        Reply.status(205).withBody('x').body() == 'x'

        where:
        status << [204, 304]
    }
}
