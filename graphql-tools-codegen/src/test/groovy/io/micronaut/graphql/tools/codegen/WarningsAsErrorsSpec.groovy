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
package io.micronaut.graphql.tools.codegen

import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path

class WarningsAsErrorsSpec extends Specification {

    @TempDir Path dir

    static final String SERVER_SCHEMA = 'directive @admin on INPUT_FIELD_DEFINITION\n\n' +
            'input ProbeInput {\n  secret: String @admin\n}\n\ntype Query {\n  probe(filter: ProbeInput): String\n}\n'

    static final String CLIENT_SCHEMA = 'type Query { user(filter: Filter, tag: String! @deprecated): String }\n' +
            'input Filter { old: String! @deprecated(reason: "use name")  name: String }\n'

    def "the default keeps a warning a warning and writes the files"() {
        when:
        def result = server(Options.builder().packageName('com.example').directiveAnnotations([admin: 'io.micronaut.security.annotation.Secured("ADMIN")']).build())

        then:
        !result.hasErrors()
        !result.files().empty
        result.diagnostics()*.code() == [Diagnostic.UNENFORCED_INPUT_GUARD]
        result.diagnostics()[0].severity() == Diagnostic.Severity.WARNING
    }

    def "warningsAsErrors fails a server generation on a warning and writes no file"() {
        when:
        def result = server(Options.builder().packageName('com.example').warningsAsErrors(true)
                .directiveAnnotations([admin: 'io.micronaut.security.annotation.Secured("ADMIN")']).build())

        then:
        result.hasErrors()
        result.files().empty
        result.diagnostics()*.code() == [Diagnostic.UNENFORCED_INPUT_GUARD]
        result.diagnostics()[0].severity() == Diagnostic.Severity.ERROR
        result.diagnostics()[0].optionName() == 'directiveAnnotations.admin'
        result.diagnostics()[0].message().contains('ProbeInput.secret')
    }

    @Unroll
    def "warningsAsErrors #flag on an object type guard: errors #errors"() {
        when:
        def result = server(Options.builder().packageName('com.example').warningsAsErrors(flag)
                .directiveAnnotations([admin: 'io.micronaut.security.annotation.Secured("ADMIN")']).build(),
                DirectiveAnnotationsSpec.OBJECT_GUARD_SCHEMA)

        then:
        result.hasErrors() == errors
        result.files().empty == errors
        result.diagnostics()*.code() == [Diagnostic.UNENFORCED_TYPE_GUARD]
        result.diagnostics()[0].severity() == (errors ? Diagnostic.Severity.ERROR : Diagnostic.Severity.WARNING)

        where:
        flag  | errors
        true  | true
        false | false
    }

    @Unroll
    def "warningsAsErrors #flag in client mode: errors #errors"() {
        when:
        def result = client(Options.builder().mode(Mode.CLIENT).packageName('com.example')
                .deprecatedRequiredInputs(DeprecatedRequiredInputs.ALLOW).warningsAsErrors(flag).build())

        then:
        result.hasErrors() == errors
        result.files().empty == errors
        result.diagnostics()*.code().every { it == Diagnostic.DEPRECATED_REQUIRED_INPUT }
        !result.diagnostics().empty
        result.diagnostics().every { it.isError() == errors }

        where:
        flag  | errors
        true  | true
        false | false
    }

    def "warningsAsErrors without a warning changes nothing"() {
        when:
        def result = server(Options.builder().packageName('com.example').warningsAsErrors(true).build(), 'type Query { a: String }\n')

        then:
        !result.hasErrors()
        !result.files().empty
        result.diagnostics().empty
    }

    def "warningsAsErrors round-trips through the option map and is absent by default"() {
        expect:
        Options.builder().packageName('com.example').warningsAsErrors(true).build().toMap()['warningsAsErrors'] == 'true'
        !Options.builder().packageName('com.example').build().toMap().containsKey('warningsAsErrors')
        Options.fromMap(Options.builder().packageName('com.example').warningsAsErrors(true).build().toMap()).options().warningsAsErrors()
    }

    private GenerationResult server(Options options, String schema = SERVER_SCHEMA) {
        Files.writeString(dir.resolve('schema.graphqls'), schema)
        GraphQLCodeGenerator.builder().withSchemaFiles(dir.resolve('schema.graphqls')).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
    }

    private GenerationResult client(Options options) {
        Files.writeString(dir.resolve('schema.graphqls'), CLIENT_SCHEMA)
        Files.writeString(dir.resolve('ops.graphql'), 'query A { user(tag: \"x\") }\n')
        GraphQLCodeGenerator.builder().withSchemaFiles(dir.resolve('schema.graphqls')).withOperationFiles(dir.resolve('ops.graphql'))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
    }
}
