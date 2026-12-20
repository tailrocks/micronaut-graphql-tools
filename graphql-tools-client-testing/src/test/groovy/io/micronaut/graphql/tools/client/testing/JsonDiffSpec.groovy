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
import spock.lang.Specification

/** The differences of two trees, as the wire assertions list them: numbers by numeric value, and a path name that is safe to print. */
class JsonDiffSpec extends Specification {

    private static List<String> diff(JsonNode expected, JsonNode actual) {
        JsonDiff.differences('$', expected, actual)
    }

    void "a number is compared by its numeric value, whatever the type of its node"() {
        expect:
        diff(expected, actual).empty

        where:
        expected                                                        | actual
        JsonNode.createNumberNode(1)                                    | JsonNode.createNumberNode(1.0d)
        JsonNode.createNumberNode(1.0d)                                 | JsonNode.createNumberNode(1)
        JsonNode.createNumberNode(1)                                    | JsonNode.createNumberNode(new BigDecimal('1.000'))
        JsonNode.createNumberNode(7)                                    | JsonNode.createNumberNode(7L)
        JsonNode.createNumberNode(7L)                                   | JsonNode.createNumberNode(7)
        JsonNode.createNumberNode(7)                                    | JsonNode.createNumberNode(new BigInteger('7'))
        JsonNode.createNumberNode(9007199254740993L)                    | JsonNode.createNumberNode(new BigInteger('9007199254740993'))
        JsonNode.createNumberNode(2.5f)                                 | JsonNode.createNumberNode(2.5d)
    }

    void "two numbers of different values differ, and an integer of any size is exact"() {
        expect:
        diff(expected, actual).size() == 1

        where:
        expected                                                        | actual
        JsonNode.createNumberNode(1)                                    | JsonNode.createNumberNode(2)
        JsonNode.createNumberNode(1)                                    | JsonNode.createNumberNode(1.5d)
        JsonNode.createNumberNode(9007199254740993L)                    | JsonNode.createNumberNode(9007199254740992L)
        JsonNode.createNumberNode(new BigInteger('123456789012345678901234567890')) |
                JsonNode.createNumberNode(new BigInteger('123456789012345678901234567891'))
        JsonNode.createNumberNode(new BigInteger('123456789012345678901234567890')) |
                JsonNode.createNumberNode(new BigInteger('123456789012345678901234567890').add(BigInteger.TWO.pow(70)))
    }

    void "a number inside an array or an object is compared by value too"() {
        expect:
        diff(JsonNode.createArrayNode([JsonNode.createNumberNode(1)]),
                JsonNode.createArrayNode([JsonNode.createNumberNode(1.0d)])).empty
        diff(JsonNode.createObjectNode([a: JsonNode.createNumberNode(1L)]),
                JsonNode.createObjectNode([a: JsonNode.createNumberNode(1)])).empty
    }

    void "a number is written in a message as its node renders it"() {
        expect:
        diff(JsonNode.createNumberNode(2.5d), JsonNode.createNumberNode(1.0d)) == ['$: expected 2.5 but was 1.0']
        diff(JsonNode.createNumberNode(2), JsonNode.createNumberNode(new BigDecimal('3.10'))) == ['$: expected 2 but was 3.10']
    }

    void "a control character in a member name is escaped in its path, so that a path is one line"() {
        given:
        def expected = JsonNode.createObjectNode([(name): JsonNode.createNumberNode(1)])
        def actual = JsonNode.createObjectNode([(name): JsonNode.createNumberNode(2)])

        expect:
        diff(expected, actual) == ["\$['${written}']: expected 1 but was 2".toString()]

        where:
        name         | written
        'a\nb'       | 'a\\nb'
        'a\rb'       | 'a\\rb'
        'a\tb'       | 'a\\tb'
        'a\u0000b'   | 'a\\u0000b'
        'a\u001fb'   | 'a\\u001fb'
        'a\bb'       | 'a\\u0008b'
        'a\fb'       | 'a\\u000cb'
        'it\'s'      | 'it\\\'s'
        'a\\b'       | 'a\\\\b'
        'a\u007fb'   | 'a\\u007fb'
        'a\u0080b'   | 'a\\u0080b'
        'a\u0085b'   | 'a\\u0085b'
        'a\u009fb'   | 'a\\u009fb'
        'a\u2028b'   | 'a\\u2028b'
        'a\u2029b'   | 'a\\u2029b'
    }

    void "a character that is printable is written as it is in a path"() {
        given:
        def expected = JsonNode.createObjectNode([(name): JsonNode.createNumberNode(1)])
        def actual = JsonNode.createObjectNode([(name): JsonNode.createNumberNode(2)])

        expect:
        diff(expected, actual) == ["\$['${name}']: expected 1 but was 2".toString()]

        where:
        name << ['a\u00a0b', 'a\u00a1b', 'a b', 'café', '中', 'a\u2027b', 'a\u202fb', 'a\u00ffb']
    }

    void "a number that is not finite is compared as a double, and is a difference and not an exception"() {
        expect:
        diff(expected, actual).size() == differences

        where:
        expected                                          | actual                                            | differences
        JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | 0
        JsonNode.createNumberNode(Double.NEGATIVE_INFINITY) | JsonNode.createNumberNode(Double.NEGATIVE_INFINITY) | 0
        JsonNode.createNumberNode(Double.NaN)               | JsonNode.createNumberNode(Double.NaN)               | 0
        JsonNode.createNumberNode(Float.POSITIVE_INFINITY)  | JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | 0
        JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | JsonNode.createNumberNode(Double.NEGATIVE_INFINITY) | 1
        JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | JsonNode.createNumberNode(1)                        | 1
        JsonNode.createNumberNode(1)                        | JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | 1
        JsonNode.createNumberNode(Double.NaN)               | JsonNode.createNumberNode(1.5d)                     | 1
        JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | JsonNode.createNumberNode(Double.NaN)               | 1
        JsonNode.createNumberNode(new BigDecimal('1e999'))  | JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | 1
        JsonNode.createNumberNode(Double.POSITIVE_INFINITY) | JsonNode.createNumberNode(new BigInteger('10').pow(400)) | 1
    }

    void "numbers too large for a double read as the same infinity, so they compare equal"() {
        given:
        def mapper = JsonText.defaultMapper()

        expect:
        diff(JsonText.parseOrNull(mapper, expected.getBytes('UTF-8')), JsonText.parseOrNull(mapper, actual.getBytes('UTF-8'))).empty

        where:
        expected | actual
        '1e999'  | '2e999'
        '-1e999' | '-3e999'
    }

    void "a number that is not finite is written in a message as its node renders it"() {
        expect:
        diff(JsonNode.createNumberNode(Double.POSITIVE_INFINITY), JsonNode.createNumberNode(1)) == ['$: expected Infinity but was 1']
    }
}
