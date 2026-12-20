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
 * messages of the GraphQL errors and the excerpt of a body, for a request without a secret, and the messages of exceptions.
 */
class RedactionSpec extends Specification {

    private static Redaction of(Map<String, String> headers = [:], String endpoint = 'http://localhost/graphql') {
        Redaction.of(SchemaDownloadRequest.of(endpoint, headers, null, null, null))
    }

    def "a request has a secret when a header value or the query or the fragment of the endpoint has four characters, or a path segment has eight"() {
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
        [:]                      | 'http://localhost/v1/cap-t0k3n-9f8e7d/graphql' | true
        [:]                      | 'http://localhost/api/v1/graphql'     | false
        [:]                      | 'http://localhost/abcdefg'            | false
        [:]                      | 'http://localhost/abcdefgh'           | true
        [:]                      | 'http://localhost/a/b%2Fc/abcdefgh'   | true
        [:]                      | 'http://localhost/a/__schema'         | true
    }

    def "each segment of the path of eight characters or more is hidden, and a short segment, or the path as a whole, is not"() {
        given:
        def redaction = of([:], 'http://localhost/v1/cap-t0k3n-9f8e7d/graphql')

        expect:
        redaction.apply('route /v1/cap-t0k3n-9f8e7d/graphql missing') == 'route /v1/***/graphql missing'
        redaction.apply('token cap-t0k3n-9f8e7d seen') == 'token *** seen'
        redaction.apply('no handler for graphql in v1') == 'no handler for graphql in v1'
        redaction.hasSecrets()
    }

    def "the value and the name of a matrix parameter in a path segment are hidden on their own"() {
        given:
        def redaction = of([:], 'http://localhost/graphql;token=s3cr3t-c4p-t0k3n')

        expect:
        redaction.apply('bad token s3cr3t-c4p-t0k3n') == 'bad token ***'
        redaction.apply('route /graphql;token=s3cr3t-c4p-t0k3n') == 'route /***'
        redaction.hasSecrets()
    }

    def "a path with only short segments hides nothing, whatever its length"() {
        given:
        def redaction = of([:], endpoint)

        expect:
        redaction.apply('cannot POST /graphql and /api/v1/graphql') == 'cannot POST /graphql and /api/v1/graphql'
        !redaction.hasSecrets()

        where:
        endpoint << ['http://localhost/graphql', 'http://localhost/api/v1/graphql', 'http://localhost/api']
    }

    def "a segment of the path is hidden whatever the case of the text, for a router can lower-case the path"() {
        given:
        def redaction = of([:], 'http://localhost/v1/Cap-T0k3n-9F8e7D/to%2Fken-ABCdef/graphql')

        expect:
        def text = redaction.applyToBody(body)
        text.contains(Redaction.MASK)
        !text.toLowerCase().contains('t0k3n')
        !text.toLowerCase().contains('ken-abcdef')

        where:
        body << ['no route /v1/cap-t0k3n-9f8e7d/graphql', 'no route /V1/CAP-T0K3N-9F8E7D/GRAPHQL', 'bad to/ken-abcdef', 'bad TO%2FKEN-ABCDEF',
                 'bad to%2fken-abcdef', '{"path":"\\/v1\\/cap-t0k3n-9f8e7d"}']
    }

    def "a header value is hidden whatever the case of the text"() {
        expect:
        of(['X-Api-Key': 'Key-S3cret-77']).apply('bad key KEY-s3cret-77 here') == 'bad key *** here'
    }

    def "a path that a server writes decoded, with lower-case escapes or in a JSON string is hidden"() {
        given:
        def redaction = of([:], 'http://localhost/v1/to%2Fken-abcdef/graphql')

        expect:
        !redaction.applyToBody(text).contains('ken-abcdef')

        where:
        text << ['bad to/ken-abcdef', 'bad to%2fken-abcdef', 'bad to%2Fken-abcdef', 'bad /v1/to%2fken-abcdef/graphql', '{"path":"\\/v1\\/to\\/ken-abcdef\\/graphql"}']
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

    def "a header value in the text of a server is hidden"() {
        given:
        def redaction = of(['Authorization': 'Bearer s3cret-token-9', 'X-Api-Key': 'key-s3cret-77'])

        expect:
        def text = redaction.apply('invalid credentials Bearer s3cret-token-9 and key-s3cret-77')
        text.contains('invalid credentials')
        text.contains(Redaction.MASK)
        !text.contains('s3cret')
    }

    def "a part of a header value, a decoded credential and an escaped value are hidden as well"() {
        given:
        def basic = 'Basic ' + Base64.encoder.encodeToString('alice:p4ssw0rd-s3cret'.getBytes('UTF-8'))
        def redaction = of(['Authorization': basic, 'X-Quoted': 'q"uo\\ted-s3cret'])

        expect:
        def result = redaction.apply(text)
        result.contains(Redaction.MASK)
        !result.contains('s3cret')
        !result.contains('p4ssw0rd')

        where:
        text << ['user alice p4ssw0rd-s3cret', 'the password p4ssw0rd-s3cret', 'json {"v":"q\\"uo\\\\ted-s3cret"}', 'raw q"uo\\ted-s3cret']
    }

    def "the query of the endpoint is hidden when a server echoes the URL"() {
        given:
        def redaction = of([:], 'http://localhost/graphql?apikey=qk-s3cret-1234&x=y')

        expect:
        def text = redaction.apply('failed for /graphql?apikey=qk-s3cret-1234&x=y key qk-s3cret-1234&x=y')
        text.contains('failed for /graphql?***')
        !text.contains('s3cret')
        !text.contains('apikey=')
    }

    def "a value with a space is hidden in both of its URL encodings and as written"() {
        expect:
        def text = of([:], 'http://localhost/graphql?apikey=qk+s3cret-55').apply(body)
        text.contains(Redaction.MASK)
        !text.contains('s3cret')

        where:
        body << ['bad apikey qk+s3cret-55', 'bad apikey qk%20s3cret-55', 'bad apikey qk s3cret-55']
    }

    def "a secret that a header value and a query value share the encodings with is hidden in every one"() {
        expect:
        def text = of(['X-Api-Key': 'k/s3cr\u00e9t-91'], 'http://localhost/graphql?apikey=qk%2Fp4ss-55').apply(body)
        text.contains(Redaction.MASK)
        !text.contains('s3cr')
        !text.contains('p4ss')

        where:
        body << ['bad key k%2fs3cr%c3%a9t-91', 'bad apikey qk%2fp4ss-55']
    }

    def "a text without a secret is left as it is"() {
        expect:
        of(['X-Debug': '1']).applyToBody('failed 1 of 10 checks') == 'failed 1 of 10 checks'
    }
}
