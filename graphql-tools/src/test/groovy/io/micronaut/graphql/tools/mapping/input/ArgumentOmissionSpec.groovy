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
package io.micronaut.graphql.tools.mapping.input

import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.input.ArgumentValue

/**
 * The state API of {@link ArgumentValue}, a unit contract with no binding. The startup rules and the omission of arguments and
 * input fields moved to the corpus cases under input/ (#807).
 */
class ArgumentOmissionSpec extends AbstractSpec {

    void "ArgumentValue states"() {
        expect:
        ArgumentValue.omitted().isOmitted()
        !ArgumentValue.omitted().isNull()
        !ArgumentValue.omitted().isPresent()
        ArgumentValue.ofNullable(null).isNull()
        !ArgumentValue.ofNullable(null).isOmitted()
        ArgumentValue.ofNullable('a').isPresent()
        ArgumentValue.ofNullable('a').getRequired() == 'a'
        ArgumentValue.ofNullable(null).isPresent()
        ArgumentValue.ofNullable(null).orElse('b') == null
        ArgumentValue.omitted().orElse('b') == 'b'
        !ArgumentValue.omitted().hasValue()
        !ArgumentValue.ofNullable(null).hasValue()
        ArgumentValue.ofNullable('a').hasValue()
        ArgumentValue.ofNullable('a') == ArgumentValue.ofNullable('a')
        ArgumentValue.omitted() != ArgumentValue.ofNullable(null)

        when:
        ArgumentValue.omitted().getRequired()

        then:
        thrown(NoSuchElementException)
    }

    void "ArgumentValue asOptional and ifPresent: only a provided non-null value is present"() {
        given:
        def seen = []

        expect:
        ArgumentValue.omitted().asOptional() == Optional.empty()
        ArgumentValue.ofNullable(null).asOptional() == Optional.empty()
        !ArgumentValue.ofNullable(null).isOmitted()
        ArgumentValue.ofNullable('a').asOptional() == Optional.of('a')

        when:
        ArgumentValue.omitted().ifPresent { seen << it }
        ArgumentValue.ofNullable(null).ifPresent { seen << it }
        ArgumentValue.ofNullable('a').ifPresent { seen << it }

        then:
        seen == ['a']
    }

}
