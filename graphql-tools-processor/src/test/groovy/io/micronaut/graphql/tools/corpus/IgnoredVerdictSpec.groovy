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
package io.micronaut.graphql.tools.corpus

import io.micronaut.graphql.tools.binding.internal.model.AnnotationNames
import io.micronaut.graphql.tools.binding.internal.model.AnnotationView
import io.micronaut.graphql.tools.binding.internal.model.JClass
import io.micronaut.graphql.tools.binding.internal.model.JEnumConstant
import io.micronaut.graphql.tools.binding.internal.model.JProperty
import io.micronaut.graphql.tools.binding.internal.model.TypeRef
import io.micronaut.graphql.tools.binding.internal.rules.EnumTypeRules
import io.micronaut.graphql.tools.binding.internal.rules.InputTypeRules
import spock.lang.Specification

/** The ignore hatch verdicts that StrictModeChecks and InputClassChecks report. */
class IgnoredVerdictSpec extends Specification {

    void "the ignore hatch yields the ignored input property and the ignored enum constant"() {
        given:
        def view = { String... names -> def set = names as Set
            [has: { String it -> set.contains(it) },
             stringValue: { String a, String m -> Optional.empty() },
             classValues: { String a, String m -> [] }] as AnnotationView }
        def property = { String name, String... annotations ->
            [name: { name }, fieldName: { name }, type: { TypeRef.of('java.lang.String') },
             annotations: { view(annotations) }] as JProperty }
        def bookInput = [name: { 'a.BookInput' },
                         writableProperties: { [property('title'), property('internal', AnnotationNames.IGNORE)] }] as JClass
        def bookStatus = [name: { 'a.BookStatus' }, enumConstants: {
            [new JEnumConstant('PUBLISHED', view()), new JEnumConstant('POETRY', view()),
             new JEnumConstant('DRAFT', view(AnnotationNames.IGNORE))]
        }] as JClass

        when:
        def inputVerdict = InputTypeRules.check(['title'], bookInput)
        def enumVerdict = EnumTypeRules.check(['PUBLISHED'], bookStatus)

        then:
        inputVerdict.ignoredProperties() == ['a.BookInput#internal']
        inputVerdict.unmappedProperties().isEmpty()
        enumVerdict.ignoredConstants() == ['DRAFT']
        enumVerdict.unboundConstants() == ['POETRY']
    }
}
