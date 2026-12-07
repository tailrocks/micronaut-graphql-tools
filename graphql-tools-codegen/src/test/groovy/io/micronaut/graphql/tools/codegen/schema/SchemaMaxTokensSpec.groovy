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
package io.micronaut.graphql.tools.codegen.schema

import io.micronaut.graphql.tools.codegen.Diagnostic
import io.micronaut.graphql.tools.codegen.Options
import spock.lang.Specification

/**
 * The option schemaMaxTokens: unset it is the graphql-java default limit and changes nothing, a roomy limit loads the schema, a file
 * over the limit is a schema syntax error that names the option, and a value that is not positive is an invalid option.
 */
class SchemaMaxTokensSpec extends Specification {

    static final SchemaSource QUERY = new SchemaSource('query.graphqls', 'type Query { a: Int b: Int c: Int d: Int }')
    static final SchemaSource OTHER = new SchemaSource('other.graphqls', 'type Other { id: ID }')

    static Options.Builder options() {
        Options.builder().packageName('com.example')
    }

    def "an unset limit and a roomy limit give the same result"() {
        given:
        def unset = IrBuilder.fromSources([QUERY, OTHER], options().build())

        expect:
        unset.diagnostics().empty
        IrBuilder.fromSources([QUERY, OTHER], options().schemaMaxTokens(limit).build()).ir() == unset.ir()

        where:
        limit << [1000, Integer.MAX_VALUE]
    }

    def "a file over the limit is a schema syntax error that names the option and the file"() {
        when:
        def result = IrBuilder.fromSources([OTHER, QUERY], options().schemaMaxTokens(10).build())

        then:
        result.diagnostics()*.code() == [Diagnostic.SCHEMA_SYNTAX_ERROR]
        result.diagnostics()[0].message().contains('query.graphqls')
        result.diagnostics()[0].message().contains('(the limit is 10 tokens; change it with the option schemaMaxTokens)')
        result.ir().models().empty
    }

    def "a syntax error is not blamed on the limit"() {
        when:
        def result = IrBuilder.fromSources([new SchemaSource('broken.graphqls', 'type Query { a: }')], options().schemaMaxTokens(1000).build())

        then:
        result.diagnostics()*.code() == [Diagnostic.SCHEMA_SYNTAX_ERROR]
        !result.diagnostics()[0].message().contains('schemaMaxTokens')
    }

    def "a limit that is not positive is an invalid option, and the sources are still read with the default limit"() {
        when:
        def result = IrBuilder.fromSources([QUERY], options().schemaMaxTokens(value).build())

        then:
        result.diagnostics()*.code() == [Diagnostic.INVALID_OPTION_VALUE]
        result.diagnostics()[0].message() == "The option schemaMaxTokens must be positive, not ${value}."

        where:
        value << [0, -1]
    }

    def "the limit has a string form that round trips, and an unset limit is left out of it"() {
        expect:
        options().build().toMap().keySet().every { !it.startsWith('schemaMaxTokens') }
        options().schemaMaxTokens(250000).build().toMap().schemaMaxTokens == '250000'
        Options.fromMap(options().schemaMaxTokens(250000).build().toMap()).options().schemaMaxTokens() == 250000
        Options.fromMap(options().build().toMap()).options().schemaMaxTokens() == null

        when:
        def bad = Options.fromMap([packageName: 'com.example', schemaMaxTokens: 'many'])

        then:
        bad.diagnostics()*.code() == [Diagnostic.INVALID_OPTION_VALUE]
        bad.diagnostics()[0].message().contains("'many'")
    }
}
