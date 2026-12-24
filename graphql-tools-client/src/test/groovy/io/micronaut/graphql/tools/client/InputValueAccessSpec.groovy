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

import spock.lang.Specification

/**
 * The accessors of {@link InputValue} that the server's {@code ArgumentValue} has too, and {@code presentIfNotNull} and {@code map}.
 * An explicit null is present, so {@code orElse} returns it; it has no value, so {@code asOptional} and {@code ifPresent} ignore it.
 */
class InputValueAccessSpec extends Specification {

    def "presentIfNotNull sends a value, and leaves null out"() {
        expect:
        InputValue.presentIfNotNull('a') == InputValue.of('a')
        InputValue.presentIfNotNull(null).omitted
        InputValue.presentIfNotNull(null).is(InputValue.omitted())
        !InputValue.presentIfNotNull(null).null
    }

    def "isPresent is true for every value that is sent, and hasValue only for one that is not null"() {
        expect:
        InputValue.of('a').isPresent() && InputValue.of('a').hasValue()
        InputValue.nullValue().isPresent() && !InputValue.nullValue().hasValue()
        !InputValue.omitted().isPresent() && !InputValue.omitted().hasValue()
    }

    def "orElse returns the value or the explicit null, and the other for an omitted value"() {
        expect:
        InputValue.of('a').orElse('b') == 'a'
        InputValue.omitted().orElse('b') == 'b'
        InputValue.nullValue().orElse('b') == null
        InputValue.omitted().orElse(null) == null
    }

    def "asOptional is empty for an omitted value and for an explicit null"() {
        expect:
        InputValue.of('a').asOptional() == Optional.of('a')
        InputValue.omitted().asOptional() == Optional.empty()
        InputValue.nullValue().asOptional() == Optional.empty()
    }

    def "ifPresent runs the action only for a value"() {
        given:
        def seen = []

        when:
        InputValue.of('a').ifPresent { seen << it }
        InputValue.omitted().ifPresent { seen << 'omitted' }
        InputValue.nullValue().ifPresent { seen << 'null' }

        then:
        seen == ['a']
    }

    def "map changes a value and keeps an omitted value omitted and an explicit null null"() {
        expect:
        InputValue.of('abc').map { it.length() } == InputValue.of(3)
        InputValue.omitted().map { it.length() }.omitted
        InputValue.nullValue().map { it.length() }.null
    }

    def "map to null is an explicit null"() {
        expect:
        InputValue.of('abc').map { null }.null
    }

    def "map does not call the function for an omitted value or an explicit null"() {
        given:
        def calls = 0

        when:
        InputValue.omitted().map { calls++ }
        InputValue.nullValue().map { calls++ }

        then:
        calls == 0
    }
}
