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
package io.micronaut.graphql.tools

import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.internal.exceptions.AbstractMappingException
import io.micronaut.graphql.tools.internal.execution.timeout.FieldTimeoutInstrumentation
import io.micronaut.graphql.tools.internal.exceptions.BindingFailuresException
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.internal.exceptions.checks.StrictModeException
import io.micronaut.graphql.tools.internal.exceptions.input.UnmappedInputPropertiesException
import io.micronaut.graphql.tools.internal.exceptions.checks.UnreachableTypesException
import io.micronaut.graphql.tools.internal.exceptions.wiring.UnwiredDirectivesException
import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Paths

class ErrorCodesSpec extends Specification {

    void "every exception of the library is a SchemaBindingException, so it has a code"() {
        given:
        def location = Paths.get(SchemaBindingException.protectionDomain.codeSource.location.toURI())
        def dir = location.resolve('io/micronaut/graphql/tools/internal/exceptions')

        when:
        def classes = Files.walk(dir).withCloseable { stream ->
            stream.map { dir.relativize(it) }
                    .filter { it.toString().endsWith('.class') && !it.toString().contains('$') && !it.endsWith('package-info.class') }
                    // the name comes from the path elements, so a Windows separator never reaches Class.forName
                    .map { Class.forName('io.micronaut.graphql.tools.internal.exceptions.' + (it.collect { part -> part.toString() }.join('.') - '.class')) }
                    .toList()
        }

        then:
        classes.size() > 30
        classes.findAll { !SchemaBindingException.isAssignableFrom(it) }.isEmpty()
        SchemaBindingException.isAssignableFrom(AbstractMappingException)
    }

    void "the message starts with the code in square brackets, and the exception exposes the same code"() {
        given:
        def failure = new UnreachableTypesException([Orphan: 'type'])

        expect:
        failure.getCode() == BindingCode.UNREACHABLE_TYPE
        failure.message.startsWith('[unreachable-type] ')
    }

    void "unreachable enum, input and scalar types have the value-type code"() {
        expect:
        new UnreachableTypesException([Size: 'enum', Filter: 'input']).getCode() == BindingCode.UNREACHABLE_VALUE_TYPE
        new UnreachableTypesException([Size: 'enum', Orphan: 'type']).getCode() == BindingCode.UNREACHABLE_TYPE
    }

    void "an exception that holds one check has the code of that check"() {
        expect:
        new UnmappedInputPropertiesException([:]).getCode() == BindingCode.UNMAPPED_INPUT_PROPERTY
        new UnwiredDirectivesException([auth: ['Query.me']], [:]).getCode() == BindingCode.UNWIRED_DIRECTIVE
        new UnwiredDirectivesException([:], [gone: 'not declared']).getCode() == BindingCode.INVALID_INERT_DIRECTIVES
        new UnwiredDirectivesException([:], [:], [gone: 'not declared']).getCode() == BindingCode.INVALID_SCHEMA_CUSTOMIZER_DIRECTIVES
    }

    void "an aggregate has a code of its own and tags each finding with the code of the finding"() {
        given:
        def strict = new StrictModeException([BindingCode.UNBOUND_ENUM_CONSTANT, BindingCode.UNUSED_DICTIONARY_ENTRY],
                ['The enum constant a#B has no value.', 'The entry maps Ghost.'])
        def failures = new BindingFailuresException([strict, new UnreachableTypesException([Orphan: 'type'])])

        expect:
        strict.getCode() == BindingCode.STRICT_FINDINGS
        strict.message.contains('\n  1) [unbound-enum-constant] The enum constant a#B has no value.')
        strict.message.contains('\n  2) [unused-dictionary-entry] The entry maps Ghost.')
        failures.getCode() == BindingCode.BINDING_FAILURES
        failures.failures*.getCode() == [BindingCode.STRICT_FINDINGS, BindingCode.UNREACHABLE_TYPE]
        failures.message.contains('\n  2) [unreachable-type] ')
        strict.codes == [BindingCode.UNBOUND_ENUM_CONSTANT, BindingCode.UNUSED_DICTIONARY_ENTRY]
        failures.failures.size() == 2
        failures.cause.is(strict)
    }

    void "a failure about no single element has no coordinate, no failures and no codes"() {
        given:
        SchemaBindingException failure = new UnreachableTypesException([Orphan: 'type'])

        expect:
        failure.coordinate == null
        failure.mappingContext == null
        failure.failures == []
        failure.codes == []
    }

    void "the code of a field timeout is a code of a response, not a code of the binding"() {
        expect:
        FieldTimeoutInstrumentation.CODE == 'FIELD_TIMEOUT'
        !BindingCode.values()*.getCode().contains(FieldTimeoutInstrumentation.CODE)
    }
}
