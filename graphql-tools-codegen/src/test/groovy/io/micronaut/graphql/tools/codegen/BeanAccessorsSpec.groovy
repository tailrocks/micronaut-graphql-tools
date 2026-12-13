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

    def "a Groovy type implements the getter of an interface field #field, unguarded and guarded, and reads it"() {
        given:
        def files = generate(Language.GROOVY, "directive @admin on FIELD_DEFINITION\ninterface N { ${field}: Int }\n" +
                "type T implements N { ${field}: Int }\ntype G implements N { ${field}: Int @admin }\ntype D { ${field}: Int @admin }\ninput I { x: Int }",
                Options.builder().directiveAnnotations([admin: 'java.lang.Deprecated'])
                        .packageName('com.example').language(Language.GROOVY).build())
        def loader = new GroovyInMemoryCompiler().load(files)

        expect:
        ['T', 'G', 'D'].every {
            def type = loader.loadClass('com.example.model.' + it)
            def value = type.getConstructors().find { it.parameterCount == 1 }.newInstance(7)
            value."get${BeanAccessors.suffix(field)}"() == 7
        }
        files.find { it.path().endsWith('model/N.groovy') }.content().contains("get${BeanAccessors.suffix(field)}()")

        where:
        field << ['aB', 'xAxis', 'AB', 'Abc', 'a']
    }

    def "a guarded Groovy input field keeps its name: ABc and aBc are two properties, and no accessor is reported"() {
        given:
        def schema = 'directive @admin on INPUT_FIELD_DEFINITION\ninput I { ABc: Int @admin aBc: Int }\ntype T { x: Int }'
        def options = Options.builder().packageName('com.example').language(Language.GROOVY).nameConstants(NameConstants.NONE)
                .directiveAnnotations([admin: 'java.lang.Deprecated']).build()
        def loader = new GroovyInMemoryCompiler().load(generate(Language.GROOVY, schema, options))
        def type = loader.loadClass('com.example.model.I')

        expect:
        type.declaredFields*.name.findAll { !it.contains('$') && it != 'metaClass' }.toSet() == ['ABc', 'aBc'] as Set
        type.declaredMethods*.name.findAll { it.startsWith('get') && it != 'getMetaClass' }.toSet() == ['getABc', 'getaBc'] as Set
    }

    def "the name constant, not an accessor, is what makes ABc and aBc of a Groovy input collide"() {
        given:
        Path schema = Files.writeString(dir.resolve('schema.graphqls'),
                'input I { ABc: Int aBc: Int }\ntype T { x: Int }\ntype Query { q(i: I): T }\n')

        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').language(Language.GROOVY).build()).build().generate()

        then:
        result.diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        result.diagnostics()[0].message().contains('the constant A_BC')
        !result.diagnostics()[0].message().contains('getaBc')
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

    private List<GeneratedFile> generate(Language language, String types, Options options = null) {
        Path schema = Files.writeString(dir.resolve('schema.graphqls'), "${types}\ntype Query { q(i: I): T }\n")
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(options ?: Options.builder().packageName('com.example').language(language).build()).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty(): result.diagnostics().toString()
        result.files()
    }
}
