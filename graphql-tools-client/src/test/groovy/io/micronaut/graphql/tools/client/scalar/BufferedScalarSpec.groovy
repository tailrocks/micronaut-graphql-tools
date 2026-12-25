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
package io.micronaut.graphql.tools.client.scalar

import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.time.Instant

class BufferedScalarSpec extends Specification {

    private static final String FIELDS = '"count":7,"counts":[1,null,"2"],"amount":19.99,"created":1000'

    @Shared @AutoCleanup ObjectMapper mapper = ObjectMapper.create([:], 'io.micronaut.graphql.tools.client', 'io.micronaut.graphql.tools.client.scalar')

    def "a codec reads a number wherever __typename stands"() {
        expect:
        mapper.readValue(json, Found) == new Found.Order(7L, [1L, null, 2L], 19.99G, Instant.ofEpochMilli(1000))

        where:
        json << [
                '{"__typename":"Order",' + FIELDS + '}',
                '{' + FIELDS + ',"__typename":"Order"}',
                '{"count":"7","counts":["1",null,"2"],"amount":"19.99","created":1000,"__typename":"Order"}',
        ]
    }

    def "a boolean is still not a number"() {
        when:
        mapper.readValue('{"count":true,"__typename":"Order"}', Found)

        then:
        thrown(IOException)
    }
}
