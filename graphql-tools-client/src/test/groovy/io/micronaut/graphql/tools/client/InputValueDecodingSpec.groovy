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
import io.micronaut.serde.ObjectMapper
import io.micronaut.serde.exceptions.SerdeException
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Instant

/**
 * The reading of an {@link InputValue} by its deserializer: a property that is not in the JSON is omitted, JSON {@code null} is an
 * explicit null and any other value is read as the type argument says.
 */
class InputValueDecodingSpec extends Specification {

    @Shared @AutoCleanup ApplicationContext context = ApplicationContext.run()
    @Shared ObjectMapper mapper = context.getBean(ObjectMapper)

    private Models.Readable patch(String json) {
        mapper.readValue(json, Models.Readable)
    }

    @Unroll
    def "a field that is #state is read as #expected"() {
        expect:
        patch(json).title() == expected

        where:
        state       | json            | expected
        'left out'  | '{}'            | InputValue.omitted()
        'null'      | '{"title":null}' | InputValue.nullValue()
        'a value'   | '{"title":"t"}' | InputValue.of('t')
    }

    def "the three states of different fields are told apart in one object"() {
        when:
        def read = patch('{"title":null,"pages":3,"tags":[]}')

        then:
        read.title().null
        read.pages() == InputValue.of(3)
        read.tags() == InputValue.of([])
        read.nested().omitted
        read.children().omitted
    }

    def "a list, a nested object and a list of objects are read with the type argument"() {
        when:
        def read = patch('{"tags":["a","b"],"nested":{"title":"x","pages":null},"children":[{"title":"c"},{}]}')

        then:
        read.tags().value == ['a', 'b']
        read.nested().value.title() == InputValue.of('x')
        read.nested().value.pages().null
        read.nested().value.tags().omitted
        read.children().value*.title() == [InputValue.of('c'), InputValue.omitted()]
    }

    def "a null element of a list stays in the list, and a null list is an explicit null"() {
        expect:
        patch('{"tags":["a",null]}').tags().value == ['a', null]
        patch('{"tags":null}').tags().null
    }

    def "a value of the wrong type is rejected"() {
        when:
        patch('{"pages":"many"}')

        then:
        thrown(SerdeException)
    }

    def "an InputValue is read on its own with the type argument, and without one as an object"() {
        expect:
        mapper.readValue('"x"', Argument.of(InputValue, Argument.of(String))) == InputValue.of('x')
        mapper.readValue('null', Argument.of(InputValue, Argument.of(String))) == InputValue.nullValue()
        mapper.readValue('7', Argument.of(InputValue, Argument.of(Integer))) == InputValue.of(7)
    }

    def "what is written is read back to the same states"() {
        given:
        def original = new Models.Readable(InputValue.omitted(), InputValue.nullValue(), InputValue.of(['a']),
                InputValue.of(new Models.Readable(InputValue.of('n'), InputValue.omitted(), InputValue.omitted(), InputValue.omitted(), InputValue.omitted())),
                InputValue.omitted())

        expect:
        patch(mapper.writeValueAsString(original)) == original
    }

    private Models.Typed typed(String json) {
        mapper.readValue(json, Models.Typed)
    }

    def "an enum and a list of enums are read in the three states, with a null element kept"() {
        expect:
        typed('{}').shelf() == InputValue.omitted()
        typed('{}').shelves() == InputValue.omitted()
        typed('{"shelf":null,"shelves":null}').shelf() == InputValue.nullValue()
        typed('{"shelf":null,"shelves":null}').shelves() == InputValue.nullValue()
        typed('{"shelf":"REFERENCE"}').shelf() == InputValue.of(Models.Shelf.REFERENCE)
        typed('{"shelves":["FICTION",null,"REFERENCE"]}').shelves() ==
                InputValue.of([Models.Shelf.FICTION, null, Models.Shelf.REFERENCE])
    }

    def "an unknown enum value is rejected"() {
        when:
        typed('{"shelf":"MAGAZINE"}')

        then:
        thrown(SerdeException)
    }

    def "a scalar with a wire form is read through its codec, alone and in a list with a null element"() {
        expect:
        typed('{}').moment() == InputValue.omitted()
        typed('{}').moments() == InputValue.omitted()
        typed('{"moment":null,"moments":null}').moment() == InputValue.nullValue()
        typed('{"moment":null,"moments":null}').moments() == InputValue.nullValue()
        typed('{"moment":1234567890000}').moment() == InputValue.of(Instant.ofEpochMilli(1234567890000L))
        typed('{"moments":[1000,null,2000]}').moments() ==
                InputValue.of([Instant.ofEpochMilli(1000), null, Instant.ofEpochMilli(2000)])
    }

    def "a typed record is written and read back to the same states"() {
        given:
        def original = new Models.Typed(InputValue.of(Models.Shelf.FICTION), InputValue.omitted(),
                InputValue.of(Instant.ofEpochMilli(5000)), InputValue.of([Instant.ofEpochMilli(1), null]))

        expect:
        mapper.writeValueAsString(original) == '{"shelf":"FICTION","moment":5000,"moments":[1,null]}'
        typed(mapper.writeValueAsString(original)) == original
    }
}
