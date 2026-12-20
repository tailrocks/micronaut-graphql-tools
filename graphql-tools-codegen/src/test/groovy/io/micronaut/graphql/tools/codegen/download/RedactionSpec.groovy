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

/**
 * The replacement of the secrets of a request in the text of a server. A message shows only the texts that go through it: the
 * messages of the GraphQL errors, the messages of exceptions and, for a request without a secret, the excerpt of a body.
 */
class RedactionSpec extends Specification {

    private static Redaction of(Map<String, String> headers = [:], String endpoint = 'http://localhost/graphql') {
        Redaction.of(SchemaDownloadRequest.of(endpoint, headers, null, null))
    }

    def "a request has a secret when a header value or the query or the fragment of the endpoint has four characters"() {
        expect:
        of(headers, endpoint).hasSecrets() == expected

        where:
        headers                  | endpoint                              | expected
        [:]                      | 'http://localhost/graphql'            | false
        ['X-Debug': '1']         | 'http://localhost/graphql'            | false
        ['X-Debug': 'abc']       | 'http://localhost/graphql'            | false
        ['X-Api-Key': 'abcd']    | 'http://localhost/graphql'            | true
        ['Authorization': 'Bearer abcd'] | 'http://localhost/graphql'    | true
        [:]                      | 'http://localhost/graphql?token=abcd' | true
    }

    def "a secret that the server writes with JSON escapes is hidden in the raw text of a body"() {
        expect:
        def text = of(['X-Api-Key': 'ke/y-sécret-77']).applyToBody(body)
        text.contains(Redaction.MASK)
        !text.contains('cret-77')
        !text.contains('ke/y')

        where:
        body << ['{"detail":"bad key ke\\/y-s\\u00e9cret-77"}', '{"detail":"bad key ke/y-s\\u00e9cret-77"}', '{"detail":"bad key ke\\/y-sécret-77"}',
                 '{"detail":"bad key ke/y-sécret-77"}']
    }

    def "an escaped surrogate pair of a secret is hidden in the raw text of a body"() {
        expect:
        !of(['X-Api-Key': '😀-token-1234']).applyToBody('{"detail":"key \\ud83d\\ude00-token-1234"}').contains('token-1234')
    }

    def "a secret that a server writes with lower-case percent escapes or %20 is hidden"() {
        given:
        def redaction = of(['X-Api-Key': 'k/s3crét-91'], 'http://localhost/graphql?apikey=qk%2Fp4ss-55&other=pa%2fpw-66&space=a+s3cret-55')

        expect:
        def text = redaction.apply(body)
        text.contains(Redaction.MASK)
        !secrets.any { text.contains(it) }

        where:
        body                                 | secrets
        'bad key k%2fs3cr%c3%a9t-91'         | ['s3cr']
        'bad key k%2Fs3cr%C3%A9t-91'         | ['s3cr']
        'bad apikey qk%2fp4ss-55'            | ['p4ss']
        'bad apikey qk%2Fp4ss-55'            | ['p4ss']
        'bad other pa%2Fpw-66'               | ['pw-66']
        'bad other pa%2fpw-66'               | ['pw-66']
        'bad space a+s3cret-55'              | ['s3cret']
        'bad space a%20s3cret-55'            | ['s3cret']
    }

    def "a text without a secret is left as it is"() {
        expect:
        of(['X-Debug': '1']).applyToBody('failed 1 of 10 checks') == 'failed 1 of 10 checks'
    }
}
