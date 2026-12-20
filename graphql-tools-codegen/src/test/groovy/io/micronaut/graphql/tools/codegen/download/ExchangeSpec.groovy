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

import spock.lang.AutoCleanup
import spock.lang.Specification

/** The cap on the body of an answer: an answer within it is read whole, one beyond it ends the download with a clear message. */
class ExchangeSpec extends Specification {

    @AutoCleanup FakeGraphQLServer server = new FakeGraphQLServer()

    private SchemaDownloadRequest request(Long limit = 1000) {
        SchemaDownloadRequest.of(server.url(), [:], null, null, limit)
    }

    def "an answer of exactly the limit is read whole"() {
        given:
        server.canned(200, 'x' * 1000, 'text/plain')

        when:
        def response = Exchange.post(request(), '{}')

        then:
        response.status() == 200
        response.body().length() == 1000
    }

    def "an answer beyond the limit fails with the limit in the message, also when the server sends it in chunks"() {
        given:
        server.handler = { exchange, received ->
            exchange.responseHeaders.add('Content-Type', 'text/plain')
            exchange.sendResponseHeaders(200, 0)
            def chunk = ('y' * 400).getBytes('UTF-8')
            try {
                10.times { exchange.responseBody.write(chunk); exchange.responseBody.flush() }
            } catch (IOException closedByTheClient) {
                // the client stopped reading, as it should
            }
        }

        when:
        Exchange.post(request(), '{}')

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} sent more than 1000 bytes (maxResponseBytes), so the download stops. Raise maxResponseBytes only if the schema is that large."
    }

    def "a download reads at most 16 MiB unless the request says otherwise"() {
        expect:
        SchemaDownloadRequest.of(server.url(), [:], null, null, null).maxResponseBytes() == 16L * 1024 * 1024
    }

    def "an answer of 16 MiB and one byte fails with the default limit in the message"() {
        given:
        server.canned(200, 'z' * (16 * 1024 * 1024 + 1), 'text/plain')

        when:
        Exchange.post(request(null), '{}')

        then:
        def e = thrown(SchemaDownloadException)
        e.message == "The GraphQL endpoint ${server.shown()} sent more than 16777216 bytes (maxResponseBytes), so the download stops. Raise maxResponseBytes only if the schema is that large."
    }
}
