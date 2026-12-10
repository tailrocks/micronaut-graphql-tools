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

import io.micronaut.core.naming.NameUtils
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinInMemoryCompiler
import io.micronaut.graphql.tools.codegen.internal.BeanAccessors
import org.apache.groovy.util.BeanUtils
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * The naming rules that the generator repeats, compared with the tools that own them, and the schemas that those rules let through,
 * compiled.
 */
class BeanAccessorsSpec extends Specification {

    @TempDir Path dir

    // every name of up to four characters of each kind that the rules tell apart; a GraphQL name starts with no digit
    static final List<String> NAMES = (1..4).collectMany { length ->
        (1..length).inject(['']) { prefixes, ignored -> prefixes.collectMany { prefix -> ['a', 'B', '1', '_'].collect { prefix + it } } }
    }.findAll { !it.startsWith('1') }

    def "decapitalize is the rule of Micronaut"() {
        expect:
        NAMES.collect { BeanAccessors.decapitalize(it) } == NAMES.collect { NameUtils.decapitalize(it) }
        NAMES.collect { BeanAccessors.propertyOfGetter(it) } ==
                NAMES.collect { NameUtils.getPropertyNameForGetter('get' + BeanAccessors.suffix(it)) }
    }

    def "the accessor suffix of a Groovy property is the rule of Groovy"() {
        expect:
        NAMES.collect { BeanAccessors.groovySuffix(it) } == NAMES.collect { BeanUtils.capitalize(it) }
    }

    def "Groovy fields that differ in the capitals of their accessors compile"() {
        expect:
        new GroovyInMemoryCompiler().assertCompiles(generate(Language.GROOVY, 'type T { aB: Int AB: Int }\ninput I { aB: Int AB: Int }'))
    }

    def "Kotlin fields whose accessors differ in their JVM type only, and the field Class, compile"() {
        given:
        def fields = '{ aB: Int AB: String Class: Int }'

        expect:
        new KotlinInMemoryCompiler().assertCompiles(generate(Language.KOTLIN,
                "interface N ${fields}\ntype T implements N ${fields}\ninput I ${fields}"))
    }

    private List<GeneratedFile> generate(Language language, String types) {
        Path schema = Files.writeString(dir.resolve('schema.graphqls'), "${types}\ntype Query { q(i: I): T }\n")
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').language(language).build()).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty(): result.diagnostics().toString()
        result.files()
    }
}
