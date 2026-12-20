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

    def "a valid request keeps its settings, with the defaults for the timeouts and the limit"() {
        when:
        def request = SchemaDownloadRequest.of(' https://api.example.com:8443/graphql?x=1 ', ['Authorization': 'Bearer t'], null, null, null)

        then:
        request.endpoint() == URI.create('https://api.example.com:8443/graphql?x=1')
        request.headers() == ['Authorization': 'Bearer t']
        request.connectTimeout() == SchemaDownloadRequest.DEFAULT_CONNECT_TIMEOUT
        request.readTimeout() == SchemaDownloadRequest.DEFAULT_READ_TIMEOUT
        request.maxResponseBytes() == 16L * 1024 * 1024
        request.maxResponseBytes() == SchemaDownloadRequest.DEFAULT_MAX_RESPONSE_BYTES
    }

    def "the headers are a copy that cannot change"() {
        given:
        def source = ['A': '1']
        def request = SchemaDownloadRequest.of('http://localhost/graphql', source, null, null, null)

        when:
        source.put('B', '2')
        request.headers().put('C', '3')

        then:
        thrown(UnsupportedOperationException)
        request.headers() == ['A': '1']
    }

    def "the endpoint is shown as its origin, without its path, its query, its fragment and its user info"() {
        expect:
        SchemaDownloadRequest.display(URI.create(endpoint)) == expected

        where:
        endpoint                                           | expected
        'https://h.example:81/a/b?token=x#frag'            | 'https://h.example:81 (path not shown)'
        'https://api.example.com/v1/cap-t0k3n/graphql'     | 'https://api.example.com (path not shown)'
        'http://h.example'                                 | 'http://h.example (path not shown)'
    }

    def "the text of a request, and every message that names its endpoint, has no path"() {
        when:
        def request = SchemaDownloadRequest.of('https://api.example.com/v1/cap-t0k3n/graphql', [:], null, null, null)
        SchemaDownloadRequest.of('https://user:pw@api.example.com/v1/cap-t0k3n/graphql', [:], null, null, null)

        then:
        request.toString().startsWith('SchemaDownloadRequest[endpoint=https://api.example.com (path not shown), ')
        !request.toString().contains('cap-t0k3n')
        def e = thrown(SchemaDownloadException)
        e.message.contains('https://api.example.com (path not shown)')
        !e.message.contains('cap-t0k3n')
    }

    def "an invalid setting fails with a message of its own"() {
        when:
        SchemaDownloadRequest.of(endpoint, headers, connect, read, maxBytes)

        then:
        def e = thrown(SchemaDownloadException)
        e.message.contains(expected)
        !e.message.contains('s3cret')

        where:
        endpoint                              | headers                              | connect                | read                 | maxBytes | expected
        null                                  | [:]                                  | null                   | null                 | null     | 'The endpoint is not set'
        '  '                                  | [:]                                  | null                   | null                 | null     | 'The endpoint is not set'
        'not a url s3cret'                    | [:]                                  | null                   | null                 | null     | 'The endpoint is not a valid URL: Illegal character in path at index 3.'
        '/graphql'                            | [:]                                  | null                   | null                 | null     | 'absolute http or https URL'
        'ftp://example.com/graphql'           | [:]                                  | null                   | null                 | null     | 'absolute http or https URL'
        'http:///graphql'                     | [:]                                  | null                   | null                 | null     | 'absolute http or https URL'
        'https://user:s3cret@example.com/g'   | [:]                                  | null                   | null                 | null     | 'has user info'
        'https://example.com/g'               | ['Bad Name': 'v']                    | null                   | null                 | null     | "The header name 'Bad Name' is not a valid"
        'https://example.com/g'               | ['Host': 'other']                    | null                   | null                 | null     | 'The header Host is set by the HTTP client'
        'https://example.com/g'               | ['Content-Length': '1']              | null                   | null                 | null     | 'The header Content-Length is set by the HTTP client'
        'https://example.com/g'               | ['A': 'x', 'a': 'y']                 | null                   | null                 | null     | 'configured twice'
        'https://example.com/g'               | ['A': 'x\r\nInjected: s3cret']       | null                   | null                 | null     | 'The value of the header A has a line break'
        'https://example.com/g'               | ['A': null]                          | null                   | null                 | null     | 'The value of the header A is not set'
        'https://example.com/g'               | [:]                                  | Duration.ZERO          | null                 | null     | 'The connectTimeout must be positive, but it is PT0S'
        'https://example.com/g'               | [:]                                  | null                   | Duration.ofSeconds(-1) | null     | 'The readTimeout must be positive, but it is PT-1S'
        'https://example.com/g'               | [:]                                  | Duration.ofHours(2)    | null                 | null     | 'The connectTimeout must be at most PT1H, but it is PT2H'
        'https://example.com/g'               | [:]                                  | null                   | Duration.ofSeconds(3601) | null     | 'The readTimeout must be at most PT1H, but it is PT1H1S'
        'https://example.com/g'               | [:]                                  | Duration.ofSeconds(Long.MAX_VALUE) | null     | null     | 'The connectTimeout must be at most PT1H'
        'https://example.com/g'               | [:]                                  | null                   | Duration.ofDays(1_000_000_000_000L)| null     | 'The readTimeout must be at most PT1H'
        'https://example.com/g'               | [:]                                  | null                   | null                 | 0L       | 'The maxResponseBytes must be positive, but it is 0.'
        'https://example.com/g'               | [:]                                  | null                   | null                 | -5L      | 'The maxResponseBytes must be positive, but it is -5.'
        'https://example.com/g'               | [:]                                  | null                   | null                 | 268435457L | 'The maxResponseBytes must be at most 268435456, but it is 268435457.'
    }

    def "a limit of the response between one byte and 256 MiB is accepted"() {
        expect:
        SchemaDownloadRequest.of('https://example.com/g', [:], null, null, limit).maxResponseBytes() == limit

        where:
        limit << [1L, 1000L, SchemaDownloadRequest.MAX_RESPONSE_BYTES]
    }

    def "a timeout of exactly one hour is accepted"() {
        expect:
        SchemaDownloadRequest.of('https://example.com/g', [:], Duration.ofHours(1), SchemaDownloadRequest.MAX_TIMEOUT, null).readTimeout() == Duration.ofHours(1)
    }
}
