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

/** The strict parse of the kit: one JSON value with optional whitespace around it, and no byte order mark. */
class JsonTextSpec extends Specification {

    private static final String BOM = '\ufeff'

    private static JsonNode parse(String text) {
        JsonText.parseOrNull(JsonText.defaultMapper(), text.getBytes('UTF-8'))
    }

    void "a valid value is read, whatever its type, and whitespace around it is allowed"() {
        expect:
        parse(text) != null

        where:
        text << ['{"a":1}', '[1,2]', '"text"', '1', '-1.5e3', 'true', 'false', 'null', ' {"a":1} ', '\t\r\n[1]\n\n', '  7  ']
    }

    void "the text null is a null node and not a missing tree"() {
        expect:
        parse('null').isNull()
    }

    void "a bracket or an escaped quote inside a string does not end the value early, and does not hide a second value"() {
        expect:
        parse(valid) != null
        parse(valid + ' ' + valid) == null

        where:
        valid << ['{"a":"}{]["}', '["]"]', '{"a":"say \\"hi\\" }"}', '"a\\"b"', '"\\\\"', '{"a":"\\\\"}', '[{"a":["]\\"}"]}]',
                  '{"emoji":"café 中 😀 }"}']
    }

    void "text after the first value makes the text invalid, whatever the value is"() {
        expect:
        parse(text) == null

        where:
        text << ['{"a":1}{"b":2}', '{"a":1} {"b":2}', '[1] [2]', '1 2', '"a" "b"', 'true false', 'null null', '{"a":1} x', '[1,2] ]',
                 '{"a":1},', '"a"x', '1,2']
    }

    void "empty text and whitespace-only text are not JSON"() {
        expect:
        parse(text) == null

        where:
        text << ['', ' ', '\n', ' \t\r\n ']
    }

    void "text that is cut off or malformed is not JSON"() {
        expect:
        parse(text) == null

        where:
        text << ['{"a":', '{"a":1', '[1,', '"open', '{a:1}', 'nul', '{"a":1,}']
    }

    void "a byte order mark before a value is refused, whatever the value is"() {
        expect:
        JsonText.startsWithByteOrderMark((BOM + text).getBytes('UTF-8'))
        parse(BOM + text) == null
        parse(text) != null

        where:
        text << ['{"a":1}', '[1]', '"text"', '1', 'true', 'null']
    }

    void "a byte order mark is not a character of the text, so text that has none is not marked"() {
        expect:
        !JsonText.startsWithByteOrderMark(text.getBytes('UTF-8'))

        where:
        text << ['', '{"a":1}', ' ' + BOM, '{"a":"' + BOM + '"}']
    }

    void "a byte order mark inside a string is part of the string"() {
        expect:
        parse('{"a":"' + BOM + '"}').get('a').stringValue == BOM
    }

    void "text that a test wrote is parsed or refused with a message that says why, the byte order mark included"() {
        when:
        JsonText.parseOrThrow(JsonText.defaultMapper(), BOM + '{"a":1}', 'the expected text')

        then:
        def mark = thrown(IllegalArgumentException)
        mark.message == 'the expected text is not valid JSON: a byte order mark is not allowed in JSON text'

        when:
        JsonText.parseOrThrow(JsonText.defaultMapper(), '{"a":1} x', 'the expected text')

        then:
        def trailing = thrown(IllegalArgumentException)
        trailing.message == 'the expected text is not valid JSON: {"a":1} x'

        expect:
        JsonText.parseOrThrow(JsonText.defaultMapper(), ' {"a":1} ', 'the expected text').get('a').intValue == 1
    }
}
