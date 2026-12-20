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
import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification

import static io.micronaut.graphql.tools.client.testing.RequestMatcher.path

/** The server matches the path exactly: a client that adds a prefix, a trailing slash or a segment fails visibly. */
class StubServerPathsSpec extends Specification {

    @Shared @AutoCleanup GraphQLStubServer server = GraphQLStubServer.start('/graphql')

    static boolean ipv6LoopbackWorks() {
        try {
            new ServerSocket(0, 1, InetAddress.getByName('::1')).close()
            true
        } catch (IOException ignored) {
            false
        }
    }

    def setup() {
        server.replyWith(Reply.data('{"ok":true}'))
    }

    def cleanup() {
        server.reset()
    }

    void "the endpoint path answers with the stubbed reply"() {
        when:
        def answer = Wire.post(server.endpoint)

        then:
        answer.status == 200
        answer.body == '{"data":{"ok":true}}'
        server.onlyRequest.path == '/graphql'
    }

    void "#path is answered 404 and recorded"() {
        when:
        def answer = Wire.post(URI.create(server.baseUri.toString() + path))

        then:
        answer.status == 404
        answer.body.contains(path)
        server.requests*.path == [path]
        server.requests*.method == ['POST']

        where:
        path << ['/graphql/', '/graphql/graphql', '/api/graphql', '/GRAPHQL', '/graphql%2F', '/', '/graphq']
    }

    void "a request target that the JDK parser rejects is answered 400 by the JDK, before any handler, and is not recorded"() {
        when:
        def answer = Wire.raw(server.port, "POST ${target} HTTP/1.1")

        then:
        answer.status == 400
        server.requests == []

        when:
        def next = Wire.post(server.endpoint)

        then:
        next.status == 200
        server.onlyRequest.sequence == 0

        where:
        target << ['//graphql', '///', '//graphql/x']
    }

    void "the asterisk form is answered 404 by the JDK, which has no context for it, and is not recorded"() {
        when:
        def answer = Wire.raw(server.port, 'OPTIONS * HTTP/1.1')

        then:
        answer.status == 404
        server.requests == []
    }

    void "a query string does not change the match and is recorded apart"() {
        when:
        def answer = Wire.post(URI.create(server.endpoint.toString() + '?trace=1&x=%2F'))

        then:
        answer.status == 200
        server.onlyRequest.path == '/graphql'
        server.onlyRequest.rawQuery == 'trace=1&x=%2F'
    }

    void "a request without a query string records a null raw query"() {
        when:
        Wire.post(server.endpoint)

        then:
        server.onlyRequest.rawQuery == null
    }

    void "a method other than POST on the endpoint is recorded and answered by the rules"() {
        when:
        def answer = Wire.send('GET', server.endpoint)

        then:
        answer.status == 200
        server.onlyRequest.method == 'GET'
    }

    void "a route serves a second exact path, and every other path stays 404"() {
        given:
        def two = GraphQLStubServer.builder().endpoint('/graphql').route('/auth/token').build()
        two.on(path('/auth/token')).thenReply(Reply.json('{"token":"t"}'))

        when:
        def token = Wire.post(URI.create(two.baseUri.toString() + '/auth/token'), '{}')
        def trailing = Wire.post(URI.create(two.baseUri.toString() + '/auth/token/'), '{}')
        def unserved = Wire.post(URI.create(two.baseUri.toString() + '/health'), '{}')
        def endpoint = Wire.post(two.endpoint, '{}')

        then:
        token.status == 200
        token.body == '{"token":"t"}'
        trailing.status == 404
        unserved.status == 404
        endpoint.status == 500 // a served path that no rule answers
        two.requestsTo('/auth/token').size() == 1
        two.requests.size() == 4

        cleanup:
        two.close()
    }

    void "the endpoint path must start with a slash and carry no query"() {
        when:
        GraphQLStubServer.start(path)

        then:
        thrown(IllegalArgumentException)

        where:
        path << ['graphql', '', '/graphql?x=1', '/graphql#top', '//graphql', '///', '/a//b', '/a b', '/a%zz', '/a|b']
    }

    void "a route path is checked as the endpoint path is, before the server starts"() {
        when:
        GraphQLStubServer.builder().endpoint('/graphql').route(path)

        then:
        thrown(IllegalArgumentException)

        where:
        path << ['auth', '', '/auth?x=1', '/auth#top', '//auth', '/a//b', '/a b', '/a%zz']
    }

    void "a legal path with escapes and a dot builds an endpoint URI that keeps it"() {
        given:
        def two = GraphQLStubServer.builder().endpoint('/api/v1.2/graph%20ql').build()

        expect:
        two.endpoint.toString() == "http://127.0.0.1:${two.port}/api/v1.2/graph%20ql"

        cleanup:
        two.close()
    }

    void "a path with a non-ASCII character is rejected and the message names the rule and the escaped form"() {
        when:
        build.call()

        then:
        def error = thrown(IllegalArgumentException)
        error.message.contains('US-ASCII')
        error.message.contains('%C3%BC')

        where:
        build << [
                { GraphQLStubServer.start('/gr\u00fc') },
                { GraphQLStubServer.builder().endpoint('/graphql').route('/gr\u00fc') },
                { GraphQLStubServer.builder().endpoint('/\u4e2d') },
        ]
    }

    void "the percent-escaped form of a non-ASCII path is served, as a client sends it"() {
        given:
        def escaped = GraphQLStubServer.builder().endpoint('/graphql').route('/gr%C3%BC').build()
        escaped.on(path('/gr%C3%BC')).thenData('{"ok":true}')

        when:
        def answer = Wire.post(URI.create(escaped.baseUri.toString() + '/gr%C3%BC'))

        then:
        answer.status == 200
        escaped.onlyRequest.path == '/gr%C3%BC'

        cleanup:
        escaped.close()
    }

    void "a wildcard host is bound, and the URIs name the loopback address, which a client can reach"() {
        given:
        def wildcard = GraphQLStubServer.builder().endpoint('/graphql').host(InetAddress.getByName('0.0.0.0')).build()
        wildcard.replyWith(Reply.data('{}'))

        expect:
        wildcard.baseUri.host == '127.0.0.1'
        wildcard.endpoint.toString() == "http://127.0.0.1:${wildcard.port}/graphql"
        Wire.post(wildcard.endpoint).status == 200

        cleanup:
        wildcard.close()
    }

    @IgnoreIf(value = { !StubServerPathsSpec.ipv6LoopbackWorks() }, reason = 'this machine cannot bind the IPv6 loopback address')
    void "an IPv6 loopback host gives bracketed URIs that a client can reach"() {
        given:
        def v6 = GraphQLStubServer.builder().endpoint('/graphql').host(InetAddress.getByName('::1')).build()
        v6.replyWith(Reply.data('{}'))

        expect:
        v6.baseUri.toString() == "http://[0:0:0:0:0:0:0:1]:${v6.port}"
        v6.endpoint.toString() == "http://[0:0:0:0:0:0:0:1]:${v6.port}/graphql"
        Wire.post(v6.endpoint).status == 200

        cleanup:
        v6.close()
    }

    void "the builder needs an endpoint"() {
        when:
        GraphQLStubServer.builder().build()

        then:
        thrown(IllegalStateException)
    }

    void "the endpoint and the base URI name the loopback address and the port"() {
        expect:
        server.baseUri.toString() == "http://127.0.0.1:${server.port}"
        server.endpoint.toString() == "http://127.0.0.1:${server.port}/graphql"
        server.port > 0
    }
}
