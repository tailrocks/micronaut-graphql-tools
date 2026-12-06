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
package example.client

import io.micronaut.test.extensions.spock.annotation.MicronautTest
import jakarta.inject.Inject
import spock.lang.Specification

@MicronautTest
class MergedConditionsTest extends Specification {

    @Inject
    MergedConditionsClient client

    def 'a merged field is filled only when its occurrence is included'() {
        expect:
        def withYear = client.merged(true)
        withYear[0].title == 'The Fractured Sage'
        withYear[0].year == 1982

        def withoutYear = client.merged(false)
        withoutYear[0].title == 'The Fractured Sage'
        withoutYear[0].year == null
    }

    def 'a shared field and a conditional parent follow their conditions'() {
        expect:
        client.shared(true)[0].year == 1982
        client.conditionalParent(true)[0].year == 1982
    }

    def 'a literal include true and skip false keep the field'() {
        expect:
        client.includeTrue() == 'introduced introduced'
        client.skipFalse() == 'introduced introduced'
    }

    def 'a literal inline or spread that holds keeps its fields'() {
        expect:
        def inline = client.inlineIncludeTrue()[0]
        inline.id == 'ab'
        inline.year == 1982

        def spread = client.spreadSkipFalse()[0]
        spread.id == 'ab'
        spread.year == 1982
    }

    def 'a literal that never holds leaves its fields out'() {
        expect:
        client.fieldNever()[0].id == 'ab'
        client.inlineNever()[0].id == 'ab'
        client.spreadNever()[0].id == 'ab'
    }

}
