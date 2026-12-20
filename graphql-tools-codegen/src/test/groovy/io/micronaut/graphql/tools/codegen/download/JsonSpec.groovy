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

/** The JSON reader that reads the answer of a server, and the writer of the string of the request. */
class JsonSpec extends Specification {

    def "values of every JSON type are read, objects keep the order of the text"() {
        expect:
        Json.parse(text) == expected

        where:
        text                                        | expected
        'null'                                      | null
        ' true '                                    | true
        'false'                                     | false
        '0'                                         | 0L
        '-12'                                       | -12L
        '3.5'                                       | 3.5G
        '1e3'                                       | 1000G
        '-0.25E-1'                                  | -0.025G
        '12345678901234567890'                      | 12345678901234567890G
        '"a"'                                       | 'a'
        '[]'                                        | []
        '{}'                                        | [:]
        '[1, [2, {"a": null}], "x"]'                | [1L, [2L, [a: null]], 'x']
        '{"b": 1, "a": 2}'                          | [b: 1L, a: 2L]
    }

    def "an object keeps the order of its members"() {
        expect:
        Json.parse('{"b":1,"a":2,"c":3}').keySet().toList() == ['b', 'a', 'c']
    }

    def "string escapes are decoded, including unicode and surrogate pairs"() {
        expect:
        Json.parse('"\\" \\\\ \\/ \\b \\f \\n \\r \\t \\u00e9 \\ud83d\\ude00"') == '" \\ / \b \f \n \r \t \u00e9 \ud83d\ude00'
    }

    def "text that is not JSON is rejected with the place of the first error and never the text"() {
        when:
        Json.parse(text)

        then:
        def e = thrown(Json.ParseException)
        e.message.startsWith(expected)
        !e.message.contains('s3cret')

        where:
        text                      | expected
        ''                        | 'unexpected end of the text'
        '   '                     | 'unexpected end of the text'
        '{'                       | 'unexpected end of the text'
        '{"a"}'                   | "expected ':'"
        '{"a":1,}'                | 'an object member needs a name'
        '{a:1}'                   | 'an object member needs a name'
        '[1,]'                    | "unexpected character ']'"
        '[1 2]'                   | "expected ']'"
        '{"a":1 "b":2}'           | "expected '}'"
        '"abc'                    | 'a string is not closed'
        '"a\nb"'                  | 'a control character in a string must be escaped'
        '"\\x"'                   | "an unknown escape '\\x'"
        '"\\u12"'                 | 'a \\u escape needs four hexadecimal digits'
        '"\\u12zz"'               | 'a \\u escape needs four hexadecimal digits'
        'tru'                     | "unexpected character 't'"
        'nul'                     | "unexpected character 'n'"
        'True'                    | "unexpected character 'T'"
        '01'                      | 'unexpected content after the value'
        '-'                       | 'a number needs a digit'
        '1.'                      | 'a fraction needs a digit'
        '1e'                      | 'an exponent needs a digit'
        '1 2'                     | 'unexpected content after the value'
        '{} s3cret'               | 'unexpected content after the value'
        '\u00e9'                  | "unexpected character '\\u00e9'"
    }

    def "a document nested deeper than the limit is rejected, one at the limit is read"() {
        expect:
        Json.parse('[' * 256 + ']' * 256) != null

        when:
        Json.parse('[' * 300 + ']' * 300)

        then:
        def e = thrown(Json.ParseException)
        e.message.startsWith('nested deeper than 256 levels')
    }

    def "every object, array, string, number and literal counts as a value, the name of a member does not"() {
        given: 'an array, an integer, a string, null, true, an object, its array: seven values'
        def text = '[1, "a", null, true, {"k": []}]'

        expect:
        Json.parse(text, 7) != null

        when:
        Json.parse(text, 6)

        then:
        def e = thrown(Json.TooManyValues)
        e.message == 'more than 6 JSON values'
        e instanceof Json.ParseException
    }

    def "a document over the budget is rejected as soon as the budget is spent, and the message holds none of the text"() {
        when:
        Json.parse('["s3cret"' + ',0' * 100 + ']', 50)

        then:
        def e = thrown(Json.TooManyValues)
        e.message == 'more than 50 JSON values'
    }

    def "a number whose exponent does not fit is a parse error, not a NumberFormatException"() {
        when:
        Json.parse(text)

        then:
        def e = thrown(Json.ParseException)
        e.message.startsWith('the number is out of range')

        where:
        text << ['{"data":1e99999999999}', '1E-99999999999', '[-2.5e+4294967296]']
    }

    def "a number of up to MAX_NUMBER_LENGTH characters is read, and a longer one is rejected before it is converted"() {
        expect:
        Json.parse('1' * Json.MAX_NUMBER_LENGTH) instanceof BigDecimal
        Json.parse('-0.' + '5' * (Json.MAX_NUMBER_LENGTH - 3)) instanceof BigDecimal

        when:
        Json.parse(text)

        then:
        def e = thrown(Json.ParseException)
        e.message.contains('a number of more than ' + Json.MAX_NUMBER_LENGTH + ' characters')

        where:
        text << ['1' * (Json.MAX_NUMBER_LENGTH + 1), '{"data":[' + '7' * 1_000_000 + ']}', '1.' + '0' * 200 + 'e5']
    }

    def "a large exponent that fits is a number"() {
        expect:
        Json.parse('1e999999') instanceof BigDecimal
    }

    def "a string is quoted so that it reads back unchanged"() {
        expect:
        Json.quote(text) == expected
        Json.parse(Json.quote(text)) == text

        where:
        text                   | expected
        'plain'                | '"plain"'
        'a "q" \\ b'           | '"a \\"q\\" \\\\ b"'
        'line\nnext\r\tTab'    | '"line\\nnext\\r\\tTab"'
        '\u0001\u001f'         | '"\\u0001\\u001f"'
        '\u00e9 \ud83d\ude00'  | '"\u00e9 \ud83d\ude00"'
    }
}
