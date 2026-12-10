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
package io.micronaut.graphql.tools.visitor

import spock.lang.Specification

/** The options and the failure modes of the compilation : nothing is skipped silently. */
class ProcessorOptionsSpec extends Specification {

    static final String SCHEMA = 'type Query { ping: String }\n'

    static final String RESOLVER = '''
package example;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
@jakarta.inject.Singleton
@GraphQLRootResolver
public class QueryResolver {
    public String stray() { return ""; }
}'''

    private static VisitorCompilation compilation() {
        new VisitorCompilation().schema('schema.graphqls', SCHEMA).source('example.QueryResolver', RESOLVER)
    }

    def "the checks run by default and by checks=true; checks=false says so once and checks nothing"() {
        expect:
        compilation().compile().findings == ['[unbound-resolver-method] example.QueryResolver#stray()']
        compilation().option(ProcessorOptions.CHECKS, 'TRUE').compile().findings.size() == 1

        when:
        def off = compilation().option(ProcessorOptions.CHECKS, 'false').compile()

        then:
        off.success
        off.notes == ['[graphql-tools] GraphQL compile-time checks are off (micronaut.graphql.tools.processor.checks=false); startup still runs every check.']
    }

    def "an unknown key under the processor segment is an error that names the valid keys"() {
        when:
        def result = compilation().option('micronaut.graphql.tools.processor.schema.dir', '/x').compile()

        then:
        !result.success
        result.findings == ['[processor-option-unknown] -']
        result.errors[0].contains('micronaut.graphql.tools.processor.checks')
        result.errors[0].contains('micronaut.graphql.tools.processor.schema.dirs')
    }

    def "a runtime key that is present as a system property is not an option of the visitor"() {
        when:
        def result = compilation().option('micronaut.graphql.tools.strict', 'false').option('micronaut.graphql.tools.schema.locations', 'x')
                .compile()

        then:
        result.findings == ['[unbound-resolver-method] example.QueryResolver#stray()']
    }

    def "the retired key sdlDir is an error that names the new key"() {
        when:
        def result = compilation().option('micronaut.graphql.tools.sdlDir', '/x').compile()

        then:
        !result.success
        result.findings == ['[processor-option-removed] -']
        result.errors[0].contains(ProcessorOptions.SCHEMA_DIRS)

        and: 'with the checks off nothing reads a schema directory, so a leftover key is harmless'
        compilation().option('micronaut.graphql.tools.sdlDir', '/x').option(ProcessorOptions.CHECKS, 'false').compile().success
    }

    def "a retired camel case key is an error that names the dotted key, and the compiler is told the retired key is known"() {
        when:
        def result = compilation().option(old, 'x').compile()

        then:
        !result.success
        result.findings == ['[processor-option-removed] -']
        result.errors[0].contains("${old} was renamed to ${replacement}".toString())
        new GraphQLToolsVisitor().supportedOptions.contains(old)

        and: 'with the checks off nothing reads it'
        compilation().option(old, 'x').option(ProcessorOptions.CHECKS, 'false').compile().success

        where:
        old                                                      | replacement
        'micronaut.graphql.tools.processor.resolverAccessorPrefixes' | ProcessorOptions.ACCESSOR_PREFIXES
        'micronaut.graphql.tools.processor.looseNullability'         | ProcessorOptions.LOOSE_NULLABILITY
        'micronaut.graphql.tools.processor.typeClassConvention'      | ProcessorOptions.TYPE_CLASS_CONVENTION
    }

    def "every option is dot-separated lowercase, as a Micronaut processing option is"() {
        expect:
        ProcessorOptions.NAMES.every { it ==~ /micronaut(\.[a-z]+)+/ }
        ProcessorOptions.RETIRED.values().every { ProcessorOptions.NAMES.contains(it) }
        ProcessorOptions.ADVERTISED.containsAll(ProcessorOptions.NAMES)
        ProcessorOptions.ADVERTISED.containsAll(ProcessorOptions.RETIRED.keySet())
    }

    def "a value that is not a boolean is an error"() {
        when:
        def result = compilation().option(ProcessorOptions.CHECKS, 'maybe').compile()

        then:
        result.findings == ['[processor-option-invalid] -']
    }

    def "the accessor prefixes option is off by default, reads a boolean and rejects anything else"() {
        expect:
        !ProcessorOptions.read([:]).accessorPrefixes()
        ProcessorOptions.read([(ProcessorOptions.ACCESSOR_PREFIXES): value]).accessorPrefixes() == expected
        ProcessorOptions.read([(ProcessorOptions.ACCESSOR_PREFIXES): value]).errors().empty

        where:
        value   | expected
        'true'  | true
        'YES'   | true
        'on'    | true
        'false' | false
        'off'   | false
    }

    def "an accessor prefixes value that is not a boolean is an error"() {
        when:
        def options = ProcessorOptions.read([(ProcessorOptions.ACCESSOR_PREFIXES): 'maybe'])

        then:
        options.errors()*.code() == ['processor-option-invalid']
        options.errors()[0].sentence().contains(ProcessorOptions.ACCESSOR_PREFIXES)
    }

    def "the loose nullability option is ignore by default, reads a severity and rejects anything else"() {
        expect:
        ProcessorOptions.read([:]).looseNullability().token() == 'ignore'
        ProcessorOptions.read([(ProcessorOptions.LOOSE_NULLABILITY): value]).looseNullability().token() == expected
        ProcessorOptions.read([(ProcessorOptions.LOOSE_NULLABILITY): value]).errors().empty

        where:
        value  | expected
        'warn' | 'warn'
        'FAIL' | 'fail'
        'ignore' | 'ignore'
    }

    def "a loose nullability value that is not a severity is an error"() {
        when:
        def options = ProcessorOptions.read([(ProcessorOptions.LOOSE_NULLABILITY): 'maybe'])

        then:
        options.errors()*.code() == ['processor-option-invalid']
        options.errors()[0].sentence().contains(ProcessorOptions.LOOSE_NULLABILITY)
    }

    def "a directory that this system cannot use as a path is an option error, not a crash of the compiler"() {
        when:
        def options = ProcessorOptions.read([(ProcessorOptions.SCHEMA_DIRS): "ok${File.pathSeparator}bad\u0000path".toString()])

        then:
        options.errors()*.code() == ['processor-option-invalid']
        options.errors()[0].sentence().contains(ProcessorOptions.SCHEMA_DIRS)
        options.schemaDirs()*.toString() == ['ok']
    }

    def "without a schema directory the build fails on the first class it would check, unless checks=false"() {
        when:
        def result = new VisitorCompilation().withoutSchemaOption().source('example.QueryResolver', RESOLVER).compile()

        then:
        result.findings == ['[processor-schema-not-configured] -']
        result.errors[0].contains(ProcessorOptions.SCHEMA_DIRS)
        result.errors[0].contains(ProcessorOptions.CHECKS + '=false')
        new VisitorCompilation().withoutSchemaOption().option(ProcessorOptions.CHECKS, 'false').source('example.QueryResolver', RESOLVER)
                .compile().success
    }

    def "the client options are read, and an unknown key under the client segment is an unknown option, reported once"() {
        expect:
        ProcessorOptions.read([:]).clientChecks()
        ProcessorOptions.read([:]).clientDirs().empty
        !ProcessorOptions.read([(ProcessorOptions.CLIENT_CHECKS): 'off']).clientChecks()
        ProcessorOptions.read([(ProcessorOptions.CLIENT_DIRS): "a${File.pathSeparator}b".toString()]).clientDirs()*.toString() == ['a', 'b']

        when:
        def result = compilation().option('micronaut.graphql.tools.processor.client.dir', '/x').compile()

        then:
        !result.success
        result.findings == ['[processor-option-unknown] -']
        result.errors[0].contains(ProcessorOptions.CLIENT_DIRS)
        result.errors[0].contains(ProcessorOptions.CLIENT_CHECKS)
    }

    def "the deprecated required input option is error by default, allow turns it on, and another value is an option error"() {
        expect:
        !ProcessorOptions.read([:]).deprecatedRequiredInputs()
        !ProcessorOptions.read([(ProcessorOptions.DEPRECATED_REQUIRED_INPUTS): 'error']).deprecatedRequiredInputs()
        ProcessorOptions.read([(ProcessorOptions.DEPRECATED_REQUIRED_INPUTS): 'ALLOW']).deprecatedRequiredInputs()
        ProcessorOptions.read([(ProcessorOptions.DEPRECATED_REQUIRED_INPUTS): 'warn']).errors()*.code() == ['processor-option-invalid']
    }

    def "the schema token limit is unset by default, a positive integer is read, and any other value is an option error"() {
        expect:
        ProcessorOptions.read([:]).schemaMaxTokens() == null
        ProcessorOptions.read([(ProcessorOptions.SCHEMA_MAX_TOKENS): ' 250000 ']).schemaMaxTokens() == 250000
        ProcessorOptions.read([(ProcessorOptions.SCHEMA_MAX_TOKENS): '250000']).errors().empty
        ProcessorOptions.read([(ProcessorOptions.SCHEMA_MAX_TOKENS): value]).errors()*.code() == ['processor-option-invalid']
        ProcessorOptions.read([(ProcessorOptions.SCHEMA_MAX_TOKENS): value]).schemaMaxTokens() == null
        ProcessorOptions.read([(ProcessorOptions.SCHEMA_MAX_TOKENS): value]).errors()[0].sentence().contains(ProcessorOptions.SCHEMA_MAX_TOKENS)

        where:
        value << ['0', '-5', 'many', '', '1.5', '99999999999']
    }

    def "a client.checks value that is not a boolean, and a client directory that is not a path, are option errors, reported once"() {
        when:
        def result = compilation().option(ProcessorOptions.CLIENT_CHECKS, 'maybe').compile()
        def options = ProcessorOptions.read([(ProcessorOptions.CLIENT_DIRS): "ok${File.pathSeparator}bad\u0000path".toString()])

        then:
        result.findings == ['[processor-option-invalid] -']
        result.errors[0].contains(ProcessorOptions.CLIENT_CHECKS)
        options.errors()*.code() == ['processor-option-invalid']
        options.errors()[0].sentence().contains(ProcessorOptions.CLIENT_DIRS)
        options.clientDirs()*.toString() == ['ok']
    }

    def "a client whose options are wrong is not checked, and the build fails on the option alone"() {
        when:
        def result = new VisitorCompilation().option(ProcessorOptions.CLIENT_CHECKS, 'maybe')
                .clientFile('books/schema.graphqls', 'type Query { version: String }')
                .source('example.BookClient', '''
package example;
import io.micronaut.graphql.tools.client.annotation.*;
@GraphQLClient(schema = "books")
public interface BookClient {
    @GraphQLOperation("{ notInTheSchema }")
    String version();
}''').compile()

        then:
        result.findings == ['[processor-option-invalid] -']
    }

    def "the client visitor guards the client directories with the module marker, as the resolver visitor guards the schema"() {
        given:
        def other = java.nio.file.Files.createTempDirectory('client-other-module')

        when:
        def result = new VisitorCompilation().option(ProcessorOptions.MODULE_DIR, other.toString())
                .clientFile('books/schema.graphqls', 'type Query { version: String }')
                .source('example.BookClient', '''
package example;
import io.micronaut.graphql.tools.client.annotation.*;
@GraphQLClient(schema = "books")
public interface BookClient {
    @GraphQLOperation("{ version }")
    String version();
}''').compile()

        then:
        result.findings == ['[client-schema-missing] example.BookClient#version()']
        result.errors[0].contains('an earlier compilation of the same JVM')

        cleanup:
        other.toFile().deleteDir()
    }

    def "a directory that does not exist, and a directory without a schema file, fail the build"() {
        when:
        def missing = new VisitorCompilation().withoutSchemaOption().option(ProcessorOptions.SCHEMA_DIRS, '/no/such/dir')
                .source('example.QueryResolver', RESOLVER).compile()
        def empty = new VisitorCompilation().schema('readme.txt', 'no schema').source('example.QueryResolver', RESOLVER).compile()

        then:
        missing.findings == ['[processor-schema-not-found] -']
        empty.findings == ['[processor-schema-not-found] -']
    }

    def "a schema that does not parse fails the build with the file, and the classes are not checked against it"() {
        when:
        def result = new VisitorCompilation().schema('schema.graphqls', 'type Query { ping: }').source('example.QueryResolver', RESOLVER)
                .compile()

        then:
        result.findings == ['[schema-invalid] -']
        result.errors[0].contains('schema.graphqls')
    }

    def "several directories are read, and an extension in one adds fields to a type of another"() {
        given:
        def extra = File.createTempDir('graphql-visitor-extra')
        new File(extra, 'extension.graphqls').text = 'extend type Query { stray: String }\n'

        when:
        def result = compilation().extraSchemaDirectory(extra).compile()

        then:
        result.success
    }

    def "module.dir is read as an absolute path, and a path that cannot be used is an option error"() {
        expect:
        ProcessorOptions.read([:]).moduleDir() == null
        ProcessorOptions.read([(ProcessorOptions.MODULE_DIR): '/work/books'])
                .moduleDir() == java.nio.file.Path.of('/work/books')
        ProcessorOptions.read([(ProcessorOptions.MODULE_DIR): "bad\u0000path".toString()]).errors()*.code() == ['processor-option-invalid']
    }

    def "options that an earlier module of the same JVM left behind are rejected, naming the module"() {
        when:
        def stale = compilation().option(ProcessorOptions.MODULE_DIR, '/work/authors').compile()

        then:
        stale.findings == ['[processor-schema-not-configured] -']
        stale.errors[0].contains('/work/authors')
        stale.errors[0].contains('this compilation writes to')
        stale.errors[0].contains(ProcessorOptions.CHECKS + '=false')
        stale.errors[0].contains('outside the project directory')

        expect:
        compilation().option(ProcessorOptions.MODULE_DIR, '/work/authors').option(ProcessorOptions.CHECKS, 'false').compile().success
    }

    def "module.dir that contains the output of the compilation is the module's own, and without it nothing changes"() {
        expect:
        compilation().ownModuleDirOption().compile().findings == ['[unbound-resolver-method] example.QueryResolver#stray()']
        compilation().compile().findings == ['[unbound-resolver-method] example.QueryResolver#stray()']
    }

    def "a relative schema or client directory is resolved against the module directory, and an absolute one is kept"() {
        given:
        def read = ProcessorOptions.read([
                (ProcessorOptions.SCHEMA_DIRS): ['src/main/resources/graphql', '/shared/schema'].join(File.pathSeparator),
                (ProcessorOptions.CLIENT_DIRS): 'src/main/clients'])
        def module = java.nio.file.Path.of('/work/books')

        expect:
        read.resolvedAgainst(module).schemaDirs()*.toString() == ['/work/books/src/main/resources/graphql', '/shared/schema']
        read.resolvedAgainst(module).clientDirs()*.toString() == ['/work/books/src/main/clients']
        read.resolvedAgainst(null).is(read)
        read.resolvedAgainst(module).errors().isEmpty()
    }
}
