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
package io.micronaut.graphql.tools.client

import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.internal.serde.GraphQLCodec
import io.micronaut.serde.ObjectMapper
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.Unroll

import java.nio.charset.StandardCharsets

/**
 * The variables and the extensions of a request that hold only scalars are written entry by entry, without the map serializer of
 * Micronaut Serialization. They must be the bytes that this serializer writes.
 */
class GraphQLRequestVariablesEncodingSpec extends Specification {

    static final Argument<Map<String, Object>> MAP = Argument.mapOf(String, Object)

    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared @AutoCleanup ApplicationContext sorting = ApplicationContext.run(['micronaut.serde.serialization.write-sorted-map-entries': true])

    private static String encode(ApplicationContext ctx, Map<String, Object> variables, Map<String, Object> extensions = [:]) {
        def builder = GraphQLRequest.builder().document('{ a }')
        variables.each { k, v -> builder.variable(k, v) }
        extensions.each { k, v -> builder.extension(k, v) }
        new String(ctx.getBean(GraphQLCodec).encode(builder.build()), StandardCharsets.UTF_8)
    }

    private static String serde(ApplicationContext ctx, Map<String, Object> map) {
        ctx.getBean(ObjectMapper).writeValueAsString(MAP, map)
    }

    @Unroll
    def "scalar variables #variables are the bytes of the map serializer"() {
        expect:
        encode(context, variables) == '{"query":"{ a }","variables":' + serde(context, variables) + '}'
        encode(context, variables) == '{"query":"{ a }","variables":' + json + '}'

        where:
        variables                                                                       | json
        [id: 'b-1']                                                                     | '{"id":"b-1"}'
        [id: 'b-1', limit: 10]                                                          | '{"id":"b-1","limit":10}'
        [z: 1L, a: true, m: null, s: 'q"uote\n']                                        | '{"z":1,"a":true,"m":null,"s":"q\\"uote\\n"}'
        [d: 1.5d, f: 2.5f, i: 9007199254740993L, sh: (short) 3, by: (byte) 4]           | '{"d":1.5,"f":2.5,"i":9007199254740993,"sh":3,"by":4}'
        [n: null]                                                                       | '{"n":null}'
    }

    def "scalar extensions are the bytes of the map serializer"() {
        given:
        def extensions = [version: 1, sha256Hash: 'abc']

        expect:
        encode(context, [id: 'x'], extensions) == '{"query":"{ a }","variables":{"id":"x"},"extensions":' + serde(context, extensions) + '}'
    }

    def "a map that holds a value that is not a scalar is written by the map serializer"() {
        given:
        def variables = [id: 'b-1', filter: [name: 'x', tags: ['a', 'b']], when: java.time.LocalDate.of(2026, 1, 2)]

        expect:
        encode(context, variables) == '{"query":"{ a }","variables":' + serde(context, variables) + '}'
        encode(context, variables).contains('"filter":{"name":"x","tags":["a","b"]}')
    }

    def "with sorted map entries the entries of scalar variables are sorted, as the map serializer sorts them"() {
        given:
        def variables = [b: 2, a: 'x', c: null]

        expect:
        encode(sorting, variables) == '{"query":"{ a }","variables":{"a":"x","b":2,"c":null}}'
        encode(sorting, variables) == '{"query":"{ a }","variables":' + serde(sorting, variables) + '}'
        encode(context, variables) == '{"query":"{ a }","variables":{"b":2,"a":"x","c":null}}'
    }
}
