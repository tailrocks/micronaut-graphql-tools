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

import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * The option identifierMappings: a field or an enum value named like a keyword is generated under another identifier and keeps its SDL
 * name through {@code @GraphQLField}, in Java, Kotlin and Groovy.
 */
class IdentifierMappingsSpec extends Specification {

    static final String SCHEMA = '''type Query { rule: Rule! kind: Kind! lookup(input: RuleInput!, default: Int): Rule! }
input RuleInput { case: String! title: String }
interface Tagged { case: String! }
type Rule implements Tagged {
  case: String!
  default: Int
  title: String!
}
enum Kind { FAST class }
'''

    static final Map<String, String> MAPPINGS = ['Rule.case': 'caseValue', 'Rule.default': 'defaultValue', 'Kind.class': 'CLASS_VALUE',
                                                  'Tagged.case': 'caseValue', 'RuleInput.case': 'caseValue', 'Query.lookup.default': 'defaultValue']

    @TempDir Path dir

    /** The Kotlin rows of the spec, compiled by one kotlinc call; each case has a package of its own. */
    static final KotlinBatch KOTLIN = new KotlinBatch()
            .add('record') { batchFiles('k1', ModelStyle.RECORD) }
            .add('bean') { batchFiles('k2', ModelStyle.BEAN) }
            .add('enum-name') { mappedEnum('name') }
            .add('enum-ordinal') { mappedEnum('ordinal') }
            .add('enum-entries') { mappedEnum('entries') }

    private static List<GeneratedFile> mappedEnum(String value) {
        KotlinBatch.generate("enum Order { ${value} title }\ntype Query { o: Order }\n", Options.builder()
                .packageName('com.example.' + value).language(Language.KOTLIN)
                .identifierMappings([("Order.${value}".toString()): 'mapped']).build())
    }

    private static List<GeneratedFile> batchFiles(String packageSuffix, ModelStyle style) {
        KotlinBatch.generate(SCHEMA, Options.builder().packageName('com.example.' + packageSuffix).language(Language.KOTLIN)
                .modelStyle(style).identifierMappings(MAPPINGS).build())
    }

    def "Java records name the member and keep the SDL name"() {
        when:
        def files = generate(Language.JAVA, ModelStyle.RECORD)

        then:
        content(files, 'model/Rule.java').contains('@GraphQLField("case") String caseValue')
        content(files, 'model/Rule.java').contains('@GraphQLField("default") @Nullable Integer defaultValue')
        content(files, 'model/Kind.java').contains('@GraphQLField("class")')
        content(files, 'model/Kind.java').contains('CLASS_VALUE')
        content(files, 'model/Tagged.java').contains('@GraphQLField("case")')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "Java beans have accessors named from the identifier"() {
        when:
        def files = generate(Language.JAVA, ModelStyle.BEAN)

        then:
        content(files, 'model/Rule.java').contains('@GraphQLField("case")')
        content(files, 'model/Rule.java').contains('getCaseValue()')
        content(files, 'model/Rule.java').contains('setCaseValue(')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "Kotlin #style models name the member and keep the SDL name"() {
        when:
        def files = generate(Language.KOTLIN, style)

        then:
        content(files, 'model/Rule.kt').contains('@get:GraphQLField("case")')
        content(files, 'model/Rule.kt').contains('caseValue')
        content(files, 'model/Kind.kt').contains('@GraphQLField("class")')
        KOTLIN.assertCompiles(style.name().toLowerCase())

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "a guarded Groovy field with a keyword name binds one property that carries the SDL name"() {
        when:
        def result = guarded('Pet.case': 'Upper')
        def pet = content(result.files(), 'model/Pet.groovy')

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        pet.count('@GraphQLField("case")') == 1
        pet.contains('getUpper()')
        pet.contains('upper;')
        !pet.contains('String Upper;')
    }

    def "a Groovy member whose property name is a keyword fails with reserved-name"() {
        when:
        def result = guarded('Pet.case': 'Case')

        then:
        result.diagnostics().any { it.code() == Diagnostic.RESERVED_NAME && it.message().contains('property name case') }
    }

    def "a guarded Groovy field named #field whose lower-cased name is a keyword fails with a diagnostic that names the field"() {
        when:
        def result = guarded([:], field)
        def errors = result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        errors.any { it.code() == Diagnostic.RESERVED_NAME && it.message().contains("'Pet.${field}'") && it.message().contains("property name ${field.uncapitalize()} ") }
        result.hasErrors()
        result.files().isEmpty()

        where:
        field << ['Return', 'Class', 'Static']
    }

    private GenerationResult guarded(Map<String, String> mappings, String field = 'case') {
        Path schema = Files.writeString(dir.resolve("guarded-${System.nanoTime()}.graphqls"),
                "directive @admin on FIELD_DEFINITION\ntype Pet { ${field}: String @admin }\ntype Query { pet: Pet }\n")
        def options = Options.builder().packageName('com.example').language(Language.GROOVY).modelStyle(ModelStyle.BEAN)
                .identifierMappings(mappings).directiveAnnotations([admin: 'javax.annotation.processing.SupportedOptions("ADMIN")']).build()
        GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("guarded-out-${System.nanoTime()}"))
                .withOptions(options).build().generate()
    }

    def "Groovy #style models name the member and keep the SDL name"() {
        when:
        def files = generate(Language.GROOVY, style)

        then:
        content(files, 'model/Rule.groovy').contains('@GraphQLField("case")')
        content(files, 'model/Rule.groovy').contains('caseValue')
        new GroovyInMemoryCompiler().assertCompiles(files)

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "a name without an entry fails with reserved-name and the message names the option"() {
        when:
        def result = run(Language.JAVA, ModelStyle.RECORD, ['Rule.case': 'caseValue', 'Tagged.case': 'caseValue'])

        then:
        result.diagnostics()*.code() == [Diagnostic.RESERVED_NAME, Diagnostic.RESERVED_NAME, Diagnostic.RESERVED_NAME, Diagnostic.RESERVED_NAME]
        result.diagnostics()*.message().every { it.contains('identifierMappings.') }
        result.diagnostics().any { it.message().contains('identifierMappings.Rule.default') }
        result.diagnostics().any { it.message().contains('identifierMappings.RuleInput.case') }
        result.diagnostics().any { it.message().contains('identifierMappings.Query.lookup.default') }
    }

    def "Java input records and resolver contracts keep the SDL names of an input field and an argument"() {
        when:
        def files = generate(Language.JAVA, ModelStyle.RECORD)

        then:
        content(files, 'model/RuleInput.java').contains('@GraphQLField("case") String caseValue')
        files.find { it.content().contains('@GraphQLArgument("default")') }.content().contains('Integer defaultValue')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "Kotlin #style input classes and contracts keep the SDL names of an input field and an argument"() {
        when:
        def files = generate(Language.KOTLIN, style)

        then:
        content(files, 'model/RuleInput.kt').contains('@get:GraphQLField("case")')
        content(files, 'model/RuleInput.kt').contains('caseValue')
        files.find { it.content().contains('@GraphQLArgument("default")') }.content().contains('defaultValue')
        KOTLIN.assertCompiles(style.name().toLowerCase())

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "Groovy #style input classes and contracts keep the SDL names of an input field and an argument"() {
        when:
        def files = generate(Language.GROOVY, style)

        then:
        content(files, 'model/RuleInput.groovy').contains('@GraphQLField("case")')
        content(files, 'model/RuleInput.groovy').contains('caseValue')
        files.find { it.content().contains('@GraphQLArgument("default")') }.content().contains('defaultValue')
        new GroovyInMemoryCompiler().assertCompiles(files)

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "two arguments of one field with one identifier fail with name-collision naming both"() {
        when:
        def result = run(Language.JAVA, ModelStyle.RECORD, MAPPINGS + ['Query.lookup.default': 'input'])

        then:
        result.diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        result.diagnostics()[0].message().contains("names 'input' and 'default' of 'Query.lookup'")
    }

    def "an entry whose value is a keyword fails and names the entry"() {
        when:
        def result = run(Language.JAVA, ModelStyle.RECORD, MAPPINGS + ['Rule.case': 'default'])

        then:
        result.diagnostics()*.code() == [Diagnostic.INVALID_OPTION_VALUE]
        result.diagnostics()[0].optionName() == 'identifierMappings.Rule.case'
        result.diagnostics()[0].message().contains("not 'default'")
    }

    def "a Kotlin keyword is a value error only for Kotlin"() {
        expect:
        run(Language.KOTLIN, ModelStyle.RECORD, MAPPINGS + ['Rule.case': 'fun']).diagnostics()[0].message()
                .contains('The option identifierMappings.Rule.case maps the field')
        run(Language.JAVA, ModelStyle.RECORD, MAPPINGS + ['Rule.case': 'fun']).diagnostics().empty
        run(Language.KOTLIN, ModelStyle.RECORD, MAPPINGS + ['Rule.case': 'fun']).diagnostics()*.code() == [Diagnostic.RESERVED_NAME]
    }

    def "two members with one identifier fail with name-collision naming both"() {
        when:
        def result = run(Language.JAVA, ModelStyle.RECORD, MAPPINGS + ['Rule.default': 'title'])

        then:
        result.diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        result.diagnostics()[0].message().contains("names 'default' and 'title' of 'Rule'")
    }

    def "the entry #key with the value #value is an invalid option"() {
        when:
        def result = Options.builder().packageName('p').identifierMappings([(key): value]).build()
        def found = OptionsValidator.validate(result)

        then:
        found*.code() == [Diagnostic.INVALID_OPTION_VALUE]
        found[0].optionName() == "identifierMappings.${key}".toString()

        where:
        key           | value
        'case'        | 'caseValue'
        'Rule.case'   | 'class'
        'Rule.case'   | 'a-b'
        'Rule.case'   | ''
        'Rule.a.b.c'  | 'caseValue'
    }

    def "the option needs the mode SERVER"() {
        when:
        def found = OptionsValidator.validate(Options.builder().packageName('p').mode(Mode.CLIENT).identifierMappings(MAPPINGS).build())

        then:
        found*.code() == [Diagnostic.INVALID_OPTION_COMBINATION]
    }

    def "a Groovy #style argument whose lower-cased form is a keyword generates and compiles"() {
        when:
        Path schema = Files.writeString(dir.resolve("argument-${System.nanoTime()}.graphqls"), 'type Query { lookup(Default: Int, Class: String): String }\n')
        def options = Options.builder().packageName('com.example').language(Language.GROOVY).modelStyle(style).build()
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("argument-out-${System.nanoTime()}"))
                .withOptions(options).build().generate()

        then:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        new GroovyInMemoryCompiler().assertCompiles(result.files())

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "the enum value #value fails with reserved-name in Kotlin, and only there"() {
        when:
        Path schema = Files.writeString(dir.resolve("enum-${System.nanoTime()}.graphqls"), "enum Order { ${value} title }\ntype Query { o: Order }\n")
        def generate = { Language language, Map<String, String> mappings ->
            def options = Options.builder().packageName('com.example').language(language).identifierMappings(mappings).build()
            GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("enum-out-${System.nanoTime()}"))
                    .withOptions(options).build().generate()
        }
        def refused = generate(Language.KOTLIN, [:])

        then:
        refused.diagnostics()*.code() == [Diagnostic.RESERVED_NAME]
        refused.diagnostics()[0].message().contains("identifierMappings.Order.${value}.")
        generate(Language.JAVA, [:]).diagnostics().empty
        generate(Language.GROOVY, [:]).diagnostics().empty

        and: 'the entry that the message names is the way out'
        def mapped = generate(Language.KOTLIN, [("Order.${value}".toString()): 'mapped'])
        mapped.diagnostics().empty
        KOTLIN.assertCompiles("enum-${value}")
        content(mapped.files(), 'model/Order.kt').contains("@GraphQLField(\"${value}\")")

        where:
        value << ['name', 'ordinal', 'entries']
    }

    def "the enum value #value fails with reserved-name in Groovy, and not in Java or Kotlin"() {
        when:
        Path schema = Files.writeString(dir.resolve("enum-${System.nanoTime()}.graphqls"), "enum Order { ${value} title }\ntype Query { o: Order }\n")
        def generate = { Language language, Map<String, String> mappings ->
            def options = Options.builder().packageName('com.example').language(language).identifierMappings(mappings).build()
            GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("enum-out-${System.nanoTime()}"))
                    .withOptions(options).build().generate()
        }
        def refused = generate(Language.GROOVY, [:])

        then:
        refused.diagnostics()*.code() == [Diagnostic.RESERVED_NAME]
        refused.diagnostics()[0].message().contains("identifierMappings.Order.${value}.")
        generate(Language.JAVA, [:]).diagnostics().empty
        generate(Language.KOTLIN, [:]).diagnostics().empty

        and: 'the entry that the message names is the way out'
        def mapped = generate(Language.GROOVY, [("Order.${value}".toString()): 'mapped'])
        mapped.diagnostics().empty
        new GroovyInMemoryCompiler().assertCompiles(mapped.files())
        content(mapped.files(), 'model/Order.groovy').contains("@GraphQLField(\"${value}\")")

        where:
        value << ['MIN_VALUE', 'MAX_VALUE', 'metaClass', 'threadsafe']
    }

    def "the Groovy property #property of #kind fails with reserved-name, and the entries that rename it give code that compiles"() {
        when:
        Path schema = Files.writeString(dir.resolve("member-${System.nanoTime()}.graphqls"),
                (types.contains('@hidden') ? 'directive @hidden on FIELD_DEFINITION\n' : '') + types + '\n')
        def refused = generated(schema, Language.GROOVY, [:])

        then:
        !refused.diagnostics().empty
        refused.diagnostics()*.code().unique() == [Diagnostic.RESERVED_NAME]
        refused.diagnostics()[0].message().contains("Groovy property ${property}")
        generated(schema, Language.JAVA, [:]).diagnostics().empty

        and: 'the entries that the messages name are the way out'
        def mapped = generated(schema, Language.GROOVY, mappings)
        mapped.diagnostics().empty
        new GroovyInMemoryCompiler().assertCompiles(mapped.files())

        where:
        kind                          | property     | mappings                                             | types
        'an object type'              | 'metaClass'  | ['Box.metaClass': 'shape']                           | 'type Box { metaClass: String }\ntype Query { box: Box }'
        'an input type'               | 'metaClass'  | ['Filter.metaClass': 'shape']                        | 'input Filter { metaClass: String }\ntype Query { find(filter: Filter): String }'
        'an interface'                | 'metaClass'  | ['Shape.metaClass': 'shape', 'Box.metaClass': 'shape'] | 'interface Shape { metaClass: String }\ntype Box implements Shape { metaClass: String }\ntype Query { shape: Shape }'
        'an implementation of MetaClass' | 'metaClass' | ['Shape.MetaClass': 'shape', 'Box.MetaClass': 'shape'] | 'interface Shape { MetaClass: String }\ntype Box implements Shape { MetaClass: String }\ntype Query { shape: Shape }'
        'a guarded field Threadsafe'  | 'threadsafe' | ['Box.Threadsafe': 'safe']                           | 'type Box { Threadsafe: String @hidden }\ntype Query { box: Box }'
    }

    def "#kind keeps compiling in Groovy"() {
        when:
        Path schema = Files.writeString(dir.resolve("kept-${System.nanoTime()}.graphqls"), "${types}\n")
        def result = generated(schema, Language.GROOVY, [:])

        then:
        result.diagnostics().empty
        new GroovyInMemoryCompiler().assertCompiles(result.files())

        where:
        kind                                    | types
        'a field Threadsafe of an object type'  | 'type Box { Threadsafe: String }\ntype Query { box: Box }'
        'a field Threadsafe of an input type'   | 'input Filter { Threadsafe: String }\ntype Query { find(filter: Filter): String }'
        'a root field Threadsafe'               | 'type Query { Threadsafe: String }'
        'a root field and an argument metaClass' | 'type Query { metaClass(metaClass: String): String }'
        'a field MetaClass of an object type'   | 'type Box { MetaClass: String }\ntype Query { box: Box }'
    }

    private generated(Path schema, Language language, Map<String, String> mappings) {
        def annotations = Files.readString(schema).contains('@hidden') ? ['hidden': 'java.lang.Deprecated'] : [:]
        def options = Options.builder().packageName('com.example').language(language).identifierMappings(mappings)
                .directiveAnnotations(annotations).build()
        GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("member-out-${System.nanoTime()}"))
                .withOptions(options).build().generate()
    }

    private static String content(List<GeneratedFile> files, String suffix) {
        files.find { it.path().endsWith(suffix) }.content()
    }

    private List<GeneratedFile> generate(Language language, ModelStyle style) {
        def result = run(language, style, MAPPINGS)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
    }

    private GenerationResult run(Language language, ModelStyle style, Map<String, String> mappings) {
        Path schema = Files.writeString(dir.resolve("schema-${System.nanoTime()}.graphqls"), SCHEMA)
        def options = Options.builder().packageName('com.example').language(language).modelStyle(style).identifierMappings(mappings).build()
        GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve("out-${System.nanoTime()}"))
                .withOptions(options).build().generate()
    }
}
