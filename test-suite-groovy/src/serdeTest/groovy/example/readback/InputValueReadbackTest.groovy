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
package example.readback

import io.micronaut.graphql.tools.client.InputValue
import io.micronaut.serde.ObjectMapper
import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

@MicronautTest
class InputValueReadbackTest extends Specification {

    @Inject
    ObjectMapper mapper

    def 'generated input and variables records read back in both styles'() {
        expect:
        InputValueReadbackAssertions.verify(mapper) == 4
    }

    def 'only a sent non-null value has a value'() {
        expect:
        !InputValue.omitted().hasValue()
        !InputValue.nullValue().hasValue()
        InputValue.of('a').hasValue()
    }
}
