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
import io.micronaut.graphql.tools.client.internal.serde.OperationRequest
import io.micronaut.http.HttpMethod
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.nio.charset.StandardCharsets

/**
 * The three states of a nullable variable and of a nested input field, {@link InputValue}: left out writes no key, an explicit null
 * writes {@code null} and a value writes the encoded value.
 */
class InputValueEncodingSpec extends Specification {

    static final Argument<?> STRING_VALUE = Argument.of(InputValue, Argument.of(String))
    static final Argument<?> PATCH_VALUE = Argument.of(InputValue, Argument.of(Models.Patch))

    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared GraphQLCodec codec = context.getBean(GraphQLCodec)

    private String body(Map<String, Object> variables) {
        def names = variables.keySet() as String[]
        def types = names.collect { variables[it] instanceof InputValue && !(variables[it].value instanceof Models.Patch) ? STRING_VALUE : PATCH_VALUE } as Argument<?>[]
        def request = new OperationRequest('query Q($v: String) { q }', 'Q', OperationType.QUERY, HttpMethod.POST, names, types,
                variables.values() as Object[], Argument.of(Map))
        new String(codec.encode(request), StandardCharsets.UTF_8)
    }

    private static Models.Patch patch(Map<String, InputValue> fields) {
        new Models.Patch(fields.title ?: InputValue.omitted(), fields.pages ?: InputValue.omitted(), fields.tags ?: InputValue.omitted(),
                fields.nested ?: InputValue.omitted(), fields.children ?: InputValue.omitted())
    }

    def "a variable that is #state is written as #json"() {
        expect:
        body(v: value) == '{"query":"query Q($v: String) { q }","operationName":"Q","variables":' + json + '}'

        where:
        state     | value                      | json
        'omitted' | InputValue.omitted()       | '{}'
        'null'    | InputValue.nullValue()     | '{"v":null}'
        'null'    | InputValue.ofNullable(null) | '{"v":null}'
        'a value' | InputValue.of('x')         | '{"v":"x"}'
    }

    def "an omitted variable leaves its neighbours in place and in order"() {
        expect:
        body(a: InputValue.of('1'), b: InputValue.omitted(), c: InputValue.nullValue(), d: InputValue.of('4')) ==
                '{"query":"query Q($v: String) { q }","operationName":"Q","variables":{"a":"1","c":null,"d":"4"}}'
    }

    def "a field of an input object that is #state is written as #json"() {
        expect:
        body(v: InputValue.of(patch(title: value))).endsWith('"variables":{"v":' + json + '}}')

        where:
        state     | value                  | json
        'omitted' | InputValue.omitted()   | '{}'
        'null'    | InputValue.nullValue() | '{"title":null}'
        'a value' | InputValue.of('t')     | '{"title":"t"}'
    }

    def "the three states are told apart at the same time, for a number, a list and an empty list"() {
        expect:
        body(v: InputValue.of(patch(title: InputValue.omitted(), pages: InputValue.nullValue(), tags: InputValue.of(['a', 'b'])))).endsWith(
                '"variables":{"v":{"pages":null,"tags":["a","b"]}}}')
        body(v: InputValue.of(patch(tags: InputValue.of([])))).endsWith('"variables":{"v":{"tags":[]}}}')
        body(v: InputValue.of(patch(tags: InputValue.nullValue()))).endsWith('"variables":{"v":{"tags":null}}}')
    }

    def "a field of an input object at any depth, and in a list of input objects, tells the three states"() {
        given:
        def deep = patch(nested: InputValue.of(patch(nested: InputValue.of(patch(title: InputValue.nullValue(), pages: InputValue.of(3))))))
        def list = patch(children: InputValue.of([patch(title: InputValue.of('a')), patch(pages: InputValue.nullValue()), patch([:])]))

        expect:
        body(v: InputValue.of(deep)).endsWith('"variables":{"v":{"nested":{"nested":{"title":null,"pages":3}}}}}')
        body(v: InputValue.of(list)).endsWith('"variables":{"v":{"children":[{"title":"a"},{"pages":null},{}]}}}')
    }

    def "a variable that is a plain input object, not an InputValue, leaves out its omitted fields as well"() {
        given:
        def request = new OperationRequest('query Q($v: P) { q }', null, OperationType.QUERY, HttpMethod.POST, ['v'] as String[],
                [Argument.of(Models.Patch)] as Argument<?>[], [patch(title: InputValue.nullValue(), pages: InputValue.of(1))] as Object[], Argument.of(Map))

        expect:
        new String(codec.encode(request), StandardCharsets.UTF_8) == '{"query":"query Q($v: P) { q }","variables":{"v":{"title":null,"pages":1}}}'
    }

    def "the variables of a GET request are encoded the same way"() {
        given:
        def request = new OperationRequest('query Q($a: String, $b: String, $c: String) { q }', null, OperationType.QUERY, HttpMethod.GET,
                ['a', 'b', 'c'] as String[], [STRING_VALUE, STRING_VALUE, STRING_VALUE] as Argument<?>[],
                [InputValue.omitted(), InputValue.nullValue(), InputValue.of('x')] as Object[], Argument.of(Map))

        expect:
        codec.encodeVariables(request) == '{"b":null,"c":"x"}'
    }

    def "a low-level request leaves out a variable that is omitted, and replaces an earlier one"() {
        when:
        def request = GraphQLRequest.builder().document('query Q { q }')
                .variable('a', InputValue.omitted())
                .variable('b', InputValue.nullValue())
                .variable('c', InputValue.of('x'))
                .variable('d', 'earlier')
                .variable('d', InputValue.omitted())
                .variables([e: InputValue.omitted(), f: InputValue.of(patch(pages: InputValue.of(1)))])
                .build()

        then:
        request.variables.keySet() as List == ['b', 'c', 'f']
        new String(codec.encode(request), StandardCharsets.UTF_8) == '{"query":"query Q { q }","variables":{"b":null,"c":"x","f":{"pages":1}}}'
    }

    def "an omitted value of a map has no key, at any depth, in the body and in the parameters of a URL"() {
        given:
        def map = [a: InputValue.omitted(), b: InputValue.nullValue(), c: InputValue.of(1), d: null]
        def request = GraphQLRequest.builder().document('query Q { q }')
                .variable('v', map)
                .variable('list', [map, InputValue.omitted()])
                .variable('held', InputValue.of([inner: map]))
                .extension('e', map)
                .build()
        def kept = '{"b":null,"c":1,"d":null}'
        def variables = '{"v":' + kept + ',"list":[' + kept + ',null],"held":{"inner":' + kept + '}}'

        expect:
        new String(codec.encode(request), StandardCharsets.UTF_8) ==
                '{"query":"query Q { q }","variables":' + variables + ',"extensions":{"e":' + kept + '}}'
        codec.encodeValue(request.variables) == variables
        map.keySet() as List == ['a', 'b', 'c', 'd']
    }

    def "an omitted value of a map that a declarative method or an input object holds has no key"() {
        given:
        def map = [a: InputValue.omitted(), c: InputValue.of(1)]
        def names = ['v', 'held', 'bean'] as String[]
        def types = [Argument.mapOf(String, Object), Argument.of(InputValue, Argument.mapOf(String, Object)), Argument.of(Models.Open)] as Argument<?>[]
        def values = [map, InputValue.of(map), new Models.Open(InputValue.of([inner: [map]]))] as Object[]
        def request = new OperationRequest('q', null, OperationType.QUERY, HttpMethod.POST, names, types, values, Argument.of(Map))
        def variables = '{"v":{"c":1},"held":{"c":1},"bean":{"value":{"inner":[{"c":1}]}}}'

        expect:
        new String(codec.encode(request), StandardCharsets.UTF_8) == '{"query":"q","variables":' + variables + '}'
        codec.encodeVariables(request) == variables
    }

    def "a value of an InputValue is the type that its argument declares, and an explicit null is not a default"() {
        expect:
        InputValue.omitted().omitted
        InputValue.nullValue().null && !InputValue.nullValue().omitted
        InputValue.of('x').present && InputValue.of('x').value == 'x'
        InputValue.of('x').hasValue()
        !InputValue.omitted().hasValue() && !InputValue.nullValue().hasValue()
        !InputValue.omitted().present && !InputValue.nullValue().present
        InputValue.ofNullable(null) == InputValue.nullValue()
        InputValue.ofNullable('x') == InputValue.of('x')
        InputValue.omitted() != InputValue.nullValue()
        InputValue.of('x').toString() == 'InputValue[x]'
        InputValue.omitted().toString() == 'InputValue.omitted'
        InputValue.nullValue().toString() == 'InputValue.null'

        when:
        InputValue.of(null)

        then:
        thrown(NullPointerException)

        when:
        InputValue.omitted().required

        then:
        thrown(NoSuchElementException)
    }

    def "with the inclusion #inclusion a class annotated with NON_ABSENT writes the same keys, and a required empty list is written"() {
        given:
        def ctx = ApplicationContext.run(inclusion == null ? [:] : ['micronaut.serde.serialization.inclusion': inclusion])
        def other = ctx.getBean(GraphQLCodec)
        def request = new OperationRequest('q', null, OperationType.QUERY, HttpMethod.POST, ['v'] as String[],
                [Argument.of(Models.Required)] as Argument<?>[], [new Models.Required([], InputValue.omitted(), InputValue.nullValue())] as Object[],
                Argument.of(Map))

        expect:
        new String(other.encode(request), StandardCharsets.UTF_8) == '{"query":"q","variables":{"v":{"ids":[],"cleared":null}}}'

        cleanup:
        ctx?.close()

        where:
        inclusion << [null, 'ALWAYS', 'NON_EMPTY', 'NON_NULL', 'NON_ABSENT']
    }
}
