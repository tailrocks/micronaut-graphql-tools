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
package io.micronaut.graphql.tools.codegen.download

import spock.lang.Specification

import java.time.Duration

/** The settings of a download are checked when the request is made, with messages that hold no header value. */
class SchemaDownloadRequestSpec extends Specification {

    def "a valid request keeps its settings, with the defaults for the timeouts"() {
        when:
        def request = SchemaDownloadRequest.of(' https://api.example.com:8443/graphql?x=1 ', ['Authorization': 'Bearer t'], null, null)

        then:
        request.endpoint() == URI.create('https://api.example.com:8443/graphql?x=1')
        request.headers() == ['Authorization': 'Bearer t']
        request.connectTimeout() == SchemaDownloadRequest.DEFAULT_CONNECT_TIMEOUT
        request.readTimeout() == SchemaDownloadRequest.DEFAULT_READ_TIMEOUT
    }

    def "the headers are a copy that cannot change"() {
        given:
        def source = ['A': '1']
        def request = SchemaDownloadRequest.of('http://localhost/graphql', source, null, null)

        when:
        source.put('B', '2')
        request.headers().put('C', '3')

        then:
        thrown(UnsupportedOperationException)
        request.headers() == ['A': '1']
    }

    def "the endpoint is shown without its query, its fragment and its user info"() {
        expect:
        SchemaDownloadRequest.display(URI.create('https://h.example:81/a/b?token=x#frag')) == 'https://h.example:81/a/b'
    }

    def "an invalid setting fails with a message of its own"() {
        when:
        SchemaDownloadRequest.of(endpoint, headers, connect, read)

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains(expected)
        !e.message.contains('s3cret')

        where:
        endpoint                              | headers                              | connect                | read                 | expected
        null                                  | [:]                                  | null                   | null                 | 'The endpoint is not set'
        '  '                                  | [:]                                  | null                   | null                 | 'The endpoint is not set'
        'not a url s3cret'                    | [:]                                  | null                   | null                 | 'The endpoint is not a valid URL: Illegal character in path at index 3.'
        '/graphql'                            | [:]                                  | null                   | null                 | 'absolute http or https URL'
        'ftp://example.com/graphql'           | [:]                                  | null                   | null                 | 'absolute http or https URL'
        'http:///graphql'                     | [:]                                  | null                   | null                 | 'absolute http or https URL'
        'https://user:s3cret@example.com/g'   | [:]                                  | null                   | null                 | 'has user info'
        'https://example.com/g'               | ['Bad Name': 'v']                    | null                   | null                 | "The header name 'Bad Name' is not a valid"
        'https://example.com/g'               | ['Host': 'other']                    | null                   | null                 | 'The header Host is set by the HTTP client'
        'https://example.com/g'               | ['Content-Length': '1']              | null                   | null                 | 'The header Content-Length is set by the HTTP client'
        'https://example.com/g'               | ['A': 'x', 'a': 'y']                 | null                   | null                 | 'configured twice'
        'https://example.com/g'               | ['A': 'x\r\nInjected: s3cret']       | null                   | null                 | 'The value of the header A has a line break'
        'https://example.com/g'               | ['A': null]                          | null                   | null                 | 'The value of the header A is not set'
        'https://example.com/g'               | [:]                                  | Duration.ZERO          | null                 | 'The connectTimeout must be positive, but it is PT0S'
        'https://example.com/g'               | [:]                                  | null                   | Duration.ofSeconds(-1) | 'The readTimeout must be positive, but it is PT-1S'
        'https://example.com/g'               | [:]                                  | Duration.ofHours(2)    | null                 | 'The connectTimeout must be at most PT1H, but it is PT2H'
        'https://example.com/g'               | [:]                                  | null                   | Duration.ofSeconds(3601) | 'The readTimeout must be at most PT1H, but it is PT1H1S'
        'https://example.com/g'               | [:]                                  | Duration.ofSeconds(Long.MAX_VALUE) | null     | 'The connectTimeout must be at most PT1H'
        'https://example.com/g'               | [:]                                  | null                   | Duration.ofDays(1_000_000_000_000L)| 'The readTimeout must be at most PT1H'
    }

    def "a timeout of exactly one hour is accepted"() {
        expect:
        SchemaDownloadRequest.of('https://example.com/g', [:], Duration.ofHours(1), SchemaDownloadRequest.MAX_TIMEOUT).readTimeout() == Duration.ofHours(1)
    }
}
