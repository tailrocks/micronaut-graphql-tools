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

import io.micronaut.core.annotation.Introspected
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.codegen.golden.Determinism
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinInMemoryCompiler
import io.micronaut.graphql.tools.input.ArgumentValue
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.lang.reflect.ParameterizedType
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class InputRecordSpec extends Specification {

    @TempDir Path dir

    static final Path GENERATED_INPUTS = Paths.get(InputRecordSpec.getResource('/schema/generated-inputs/generated-inputs.graphqls').toURI())

    static final String SCHEMA = '''scalar Date

enum Color { RED, GREEN }

"""
A person to contact.
Ends a comment with */ here.
"""
input Contact {
  "The display name."
  name: String!
  email: String
  age: Int
  years: Int!
  score: Float!
  active: Boolean!
  ratio: Float
  flag: Boolean
  color: Color = RED
  level: Int! = 1
  tags: [String!]
  aliases: [String]
  grid: [[Int!]!]!
  address: Address
  born: Date
  oldName: String @deprecated(reason: "Use name.")
}

input Address {
  street: String!
  city: String
}

input Patch {
  note: String
  rank: Int!
}

extend input Patch {
  tags: [String!]
  address: Address
}

type Query {
  contact(input: Contact): String
}
'''

    static final String CAPITALISED_INPUT = '''input BookInput {
  Title: String!
  aB: String
}

type Book {
  id: ID!
}

type Query {
  book(input: BookInput): Book
}
'''

    def "the input types are records that match the golden snapshot and compile"() {
        given:
        def files = generate(SCHEMA)

        expect:
        new GoldenFiles().assertMatches('input-records-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "with inputStyle unset, an input with capitalised fields is a record that matches the golden snapshot and compiles"() {
        given:
        def files = generate(CAPITALISED_INPUT)

        expect:
        new GoldenFiles().assertMatchesOnly('input-bc70-default-java', files, 'com/example/model/BookInput.java')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the inputs of a schema with an omission selection match the golden snapshot and compile"() {
        given:
        def files = generate(GENERATED_INPUTS, base().packageName('example.generated').inputOmission(InputOmission.ARGUMENT_VALUE)
                .omissionFields(['ContactPatch.*', 'Address.city']).typeMappings([:]).build())

        expect:
        new GoldenFiles().assertMatches('input-omission-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the output is identical for every order of the schema files"() {
        given:
        def files = [write('a.graphqls', SCHEMA), write('b.graphqls', 'extend input Address { zip: Int }\n')]

        expect:
        Determinism.assertDeterministic(files) { order -> generate(options(), *order) }
    }

    def "a non-null Int, Float and Boolean are primitives and every other scalar position is a reference type"() {
        given:
        def contact = load().loadClass('com.example.model.Contact')
        def types = contact.recordComponents.collectEntries { [(it.name): it.genericType] }

        expect:
        types.years == int
        types.score == double
        types.active == boolean
        types.level == int
        types.age == Integer
        types.ratio == Double
        types.flag == Boolean
        types.name == String
        types.born == java.time.LocalDate
        types.color.typeName == 'com.example.model.Color'
        types.address.typeName == 'com.example.model.Address'
        elements(types.tags) == String
        elements(elements(types.grid)) == Integer
    }

    def "the components are the input fields in schema order, the fields of an extension after the base"() {
        given:
        def loader = load()

        expect:
        loader.loadClass('com.example.model.Patch').recordComponents*.name == ['note', 'rank', 'tags', 'address']
        loader.loadClass('com.example.model.Contact').recordComponents*.name.take(4) == ['name', 'email', 'age', 'years']
    }

    def "a nullable field and a nullable list element carry the nullable annotation and a non-null one does not"() {
        given:
        def contact = load().loadClass('com.example.model.Contact')
        def components = contact.recordComponents.collectEntries { [(it.name): it.annotatedType] }

        expect:
        components.email.isAnnotationPresent(Nullable)
        components.age.isAnnotationPresent(Nullable)
        components.color.isAnnotationPresent(Nullable)
        components.tags.isAnnotationPresent(Nullable)
        !((ParameterizedType) components.tags.type).actualTypeArguments[0].toString().contains('Nullable')
        elementAnnotated(components.aliases).isAnnotationPresent(Nullable)
        !elementAnnotated(components.tags).isAnnotationPresent(Nullable)
        !components.name.isAnnotationPresent(Nullable)
        !components.level.isAnnotationPresent(Nullable)
        !components.grid.isAnnotationPresent(Nullable)
    }

    def "a record is introspected, needs no annotation of the binding and has no serialization annotation"() {
        given:
        def contact = load().loadClass('com.example.model.Contact')
        def source = generate(SCHEMA).find { it.path() == 'com/example/model/Contact.java' }.content()

        expect:
        contact.isRecord()
        contact.isAnnotationPresent(Introspected)
        !contact.annotations*.annotationType()*.simpleName.contains('GraphQLInput')
        source.contains('@Introspected')
        !source.contains('@GraphQLInput')
        !source.contains('Json')
        !source.contains('Serdeable')
    }

    def "a record has value equality, so an input is a usable key"() {
        given:
        def loader = load()
        def address = loader.loadClass('com.example.model.Address')
        def patch = loader.loadClass('com.example.model.Patch')
        def first = address.getConstructors()[0].newInstance('Main', null)
        def second = address.getConstructors()[0].newInstance('Main', null)
        def other = address.getConstructors()[0].newInstance('Main', 'Town')
        def tags = ['a', 'b']

        expect:
        first == second
        first.hashCode() == second.hashCode()
        first != other
        [(first): 1][second] == 1
        patch.getConstructors()[0].newInstance(null, 1, new ArrayList(tags), first) ==
                patch.getConstructors()[0].newInstance(null, 1, new ArrayList(tags), second)
    }

    def "a description, a deprecation and a component description are documented"() {
        given:
        def source = generate(SCHEMA).find { it.path() == 'com/example/model/Contact.java' }.content()

        expect:
        source.contains('A person to contact.')
        source.contains('Ends a comment with *&#47; here.')
        source.contains('@param name The display name.')
        source.contains('@param oldName Deprecated: Use name.')
        source.contains('@Deprecated @Nullable String oldName')
    }

    def "the modelStyle does not change the inputs: they are records in every case"() {
        expect:
        generate(SCHEMA, base().modelStyle(ModelStyle.BEAN).build()).find { it.path() == 'com/example/model/Contact.java' }
                .content().contains('public record Contact(')
    }

    def "a prefix and a suffix name the record and leave the schema name to the schema"() {
        given:
        def files = generate(SCHEMA, base().typeNamePrefix('Gql').typeNameSuffix('Dto').build())

        expect:
        files*.path().contains('com/example/model/GqlContactDto.java')
        files.find { it.path() == 'com/example/model/GqlContactDto.java' }.content().contains('GqlAddressDto address')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "an input type that typeMappings maps to a class is not generated"() {
        given:
        def files = generate(SCHEMA, base().typeMappings([Date: 'java.time.LocalDate', Address: 'com.example.hand.Address']).build())

        expect:
        !files*.path().contains('com/example/model/Address.java')
        files.find { it.path() == 'com/example/model/Contact.java' }.content().contains('Address address')
    }

    def "the package of the inputs is null-marked with the JSpecify annotation"() {
        given:
        def files = generate('input Only { a: String }\n', base().nullableAnnotation('org.jspecify.annotations.Nullable').build())

        expect:
        files.find { it.path() == 'com/example/model/package-info.java' }.content().contains('@NullMarked')
        files.find { it.path() == 'com/example/model/Only.java' }.content().contains('@Nullable String a')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "an empty nullable annotation writes none"() {
        expect:
        !generate('input Only { a: String }\n', base().nullableAnnotation('').build()).find { it.path() == 'com/example/model/Only.java' }
                .content().contains('Nullable')
    }

    def "an input type has no omission without the option"() {
        expect:
        generate(SCHEMA).every { !it.content().contains('ArgumentValue') }
        ir(SCHEMA, base().build()).inputs().every { type -> type.fields().every { !it.omission() } }
    }

    def "ARGUMENT_VALUE makes every nullable field an ArgumentValue by default and never a non-null field"() {
        given:
        def files = generate(SCHEMA, base().inputOmission(InputOmission.ARGUMENT_VALUE).build())
        def contact = load(files).loadClass('com.example.model.Contact')
        def types = contact.recordComponents.collectEntries { [(it.name): it.genericType] }

        expect:
        new JavaInMemoryCompiler().assertCompiles(files)
        ['email', 'age', 'ratio', 'flag', 'color', 'tags', 'aliases', 'address', 'born', 'oldName'].every { raw(types[it]) == ArgumentValue }
        ['name', 'years', 'score', 'active', 'level', 'grid'].every { raw(types[it]) != ArgumentValue }
        types.age.actualTypeArguments[0] == Integer
        types.ratio.actualTypeArguments[0] == Double
        types.born.actualTypeArguments[0] == java.time.LocalDate
        types.color.actualTypeArguments[0].typeName == 'com.example.model.Color'
        types.address.actualTypeArguments[0].typeName == 'com.example.model.Address'
        types.tags.actualTypeArguments[0] instanceof ParameterizedType
        elements(types.tags.actualTypeArguments[0]) == String
    }

    def "an ArgumentValue of a list keeps the nullability of its elements and has no nullable annotation of its own"() {
        given:
        def files = generate(SCHEMA, base().inputOmission(InputOmission.ARGUMENT_VALUE).build())
        def source = files.find { it.path() == 'com/example/model/Contact.java' }.content()

        expect:
        source.contains('ArgumentValue<List<@Nullable String>> aliases')
        source.contains('ArgumentValue<List<String>> tags')
        source.contains('ArgumentValue<Integer> age')
        !source.contains('@Nullable ArgumentValue')
        source.contains('int years')
    }

    @Unroll
    def "omissionFields #selectors selects #expected"() {
        given:
        def files = generate(SCHEMA, base().inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(selectors).build())
        def omitted = ['Contact', 'Address', 'Patch'].collectMany { type ->
            def source = files.find { it.path() == "com/example/model/${type}.java" }.content()
            (source =~ /ArgumentValue<[^\n]*> (\w+)/).collect { type + '.' + it[1] }
        } as Set

        expect:
        omitted == expected as Set
        new JavaInMemoryCompiler().assertCompiles(files)

        where:
        selectors                      | expected
        ['Patch.note']                 | ['Patch.note']
        ['Patch.*']                    | ['Patch.note', 'Patch.tags', 'Patch.address']
        ['*.city']                     | ['Address.city']
        ['Address.*', 'Patch.note']    | ['Address.city', 'Patch.note']
        ['*.address']                  | ['Contact.address', 'Patch.address']
        ['Contact.name']               | []
        ['Nothing.*']                  | []
    }

    def "a selector that matches no nullable field is a warning, and a match of any entry is not"() {
        given:
        def result = generateResult(SCHEMA, base().inputOmission(InputOmission.ARGUMENT_VALUE)
                .omissionFields(['Patch.note', 'Patch.rank', 'Nothing.*', '*.nope']).build())
        def warnings = result.diagnostics().findAll { it.code() == Diagnostic.UNUSED_OMISSION_FIELD }

        expect:
        warnings*.optionName() == ['omissionFields.1', 'omissionFields.2', 'omissionFields.3']
        warnings.every { it.severity() == Diagnostic.Severity.WARNING }
        warnings[0].message().contains('Patch.rank')
        !result.diagnostics().any { it.isError() }
    }

    def "the omission options are reported when they do not fit together"() {
        expect:
        base().omissionFields(['Patch.note']).build().validate()*.optionName() == ['omissionFields']
        base().inputOmission(InputOmission.ARGUMENT_VALUE).mode(Mode.CLIENT).build().validate()*.optionName() == ['inputOmission']
        base().inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['Patch']).build().validate()*.optionName() == ['omissionFields.0']
    }

    def "the IR snapshot names the fields that are an ArgumentValue"() {
        given:
        def ir = ir(SCHEMA, base().inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['Patch.note']).build())
        def text = io.micronaut.graphql.tools.codegen.ir.IrSnapshot.print(ir)

        expect:
        text.contains('field note: String tri-state argument-value @')
        text.contains('field tags: [String!] tri-state @')
        text.contains('field rank: Int! required @')
    }

    def "an input of 254 parameter slots compiles and one more field is an error"() {
        given:
        def narrow = 'input Wide {\n' + (1..254).collect { "  f$it: String" }.join('\n') + '\n}\n'
        def wide = 'input Wide {\n' + (1..255).collect { "  f$it: String" }.join('\n') + '\n}\n'

        expect:
        new JavaInMemoryCompiler().assertCompiles(generate(narrow))
        def result = generateResult(wide, options())
        result.files().isEmpty()
        result.diagnostics().find { it.code() == Diagnostic.INPUT_TOO_WIDE }.with {
            assert it.isError()
            assert it.message().contains("'Wide'")
            assert it.message().contains('255 fields')
            assert it.message().contains('typeMappings.Wide')
            assert it.origin() != null
            true
        }
    }

    def "a non-null Float takes two slots, so the width counts it twice"() {
        given:
        def fits = 'input Wide {\n' + (1..126).collect { "  f$it: Float!" }.join('\n') + '\n  g: Int!\n  h: Int!\n}\n'
        def over = 'input Wide {\n' + (1..127).collect { "  f$it: Float!" }.join('\n') + '\n  g: Int!\n}\n'

        expect:
        new JavaInMemoryCompiler().assertCompiles(generate(fits))
        generateResult(over, options()).diagnostics()*.code().contains(Diagnostic.INPUT_TOO_WIDE)
        !generateResult(over.replace('Float!', 'Float'), options()).diagnostics()*.code().contains(Diagnostic.INPUT_TOO_WIDE)
    }

    def "Kotlin input data classes include copy masks and keep defaulted nullable fields as references"() {
        given:
        def fits = 'input Wide {\n' + (1..124).collect { "  f$it: Float!" }.join('\n') + '\n  label: String\n}\n'
        def tooWide = 'input Wide {\n' + (1..125).collect { "  f$it: Float!" }.join('\n') + '\n}\n'

        when:
        def fitted = generateResult(fits, base().language(Language.KOTLIN).build())

        then:
        !fitted.diagnostics()*.code().contains(Diagnostic.INPUT_TOO_WIDE)
        fitted.files().find { it.path() == 'com/example/model/Wide.kt' }.content().contains('label: String? = null')
        new KotlinInMemoryCompiler().assertLoads(fitted.files(), 'com.example.model.Wide')

        and: "the omission wrapper keeps the nullable component at one slot too"
        def omitted = generateResult(fits, base().language(Language.KOTLIN).inputOmission(InputOmission.ARGUMENT_VALUE).build())
        !omitted.diagnostics()*.code().contains(Diagnostic.INPUT_TOO_WIDE)
        omitted.files().find { it.path() == 'com/example/model/Wide.kt' }.content().contains('ArgumentValue<String>')
        new KotlinInMemoryCompiler().assertLoads(omitted.files(), 'com.example.model.Wide')

        when:
        def oversized = generateResult(tooWide, base().language(Language.KOTLIN).build())

        then:
        oversized.files().isEmpty()
        oversized.diagnostics()*.code().contains(Diagnostic.INPUT_TOO_WIDE)
    }

    def "a client counts a non-null Float with a default as one slot, because the record boxes it so a caller can leave it out"() {
        given:
        def schema = write('client.graphqls', 'input Wide {\n' + (1..128).collect { "  f$it: Float! = 1.5" }.join('\n') + '\n}\ntype Query { f(i: Wide): Int }\n')
        def operation = write('op.graphql', 'query Q($i: Wide) { f(i: $i) }\n')
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOperationFiles(operation)
                .withOutputDirectory(dir.resolve('client-out')).withOptions(base().mode(Mode.CLIENT).build()).build().generate()

        expect:
        !result.diagnostics()*.code().contains(Diagnostic.INPUT_TOO_WIDE)
        generateResult('input Wide {\n' + (1..128).collect { "  f$it: Float! = 1.5" }.join('\n') + '\n}\n', options()).diagnostics()*.code()
                .contains(Diagnostic.INPUT_TOO_WIDE)
    }

    def "an input type that typeMappings maps is not measured"() {
        given:
        def wide = 'input Wide {\n' + (1..300).collect { "  f$it: String" }.join('\n') + '\n}\n'

        expect:
        !generateResult(wide, base().typeMappings(['Wide': 'com.example.hand.Wide']).build()).diagnostics()*.code()
                .contains(Diagnostic.INPUT_TOO_WIDE)
    }

    def "an object type of 254 parameter slots compiles and one more field is an error"() {
        given:
        def narrow = 'type Wide {\n' + (1..254).collect { "  f$it: String" }.join('\n') + '\n}\n'
        def wide = 'type Wide {\n' + (1..255).collect { "  f$it: String" }.join('\n') + '\n}\n'

        expect:
        new JavaInMemoryCompiler().assertCompiles(generate(narrow))
        def result = generateResult(wide, options())
        result.files().isEmpty()
        result.diagnostics().find { it.code() == Diagnostic.MODEL_TOO_WIDE }.with {
            assert it.isError()
            assert it.message().contains("'Wide'")
            assert it.message().contains('typeMappings.Wide')
            true
        }
    }

    def "a non-null Float of an object type takes two slots, and a bean or a mapped type is not measured"() {
        given:
        def over = 'type Wide {\n' + (1..127).collect { "  f$it: Float!" }.join('\n') + '\n  g: Int!\n}\n'
        def codes = { Options o -> generateResult(over, o).diagnostics()*.code() }

        expect:
        codes(options()).contains(Diagnostic.MODEL_TOO_WIDE)
        !generateResult(over.replace('Float!', 'Float'), options()).diagnostics()*.code().contains(Diagnostic.MODEL_TOO_WIDE)
        !codes(base().modelStyle(ModelStyle.BEAN).build()).contains(Diagnostic.MODEL_TOO_WIDE)
        !codes(base().typeMappings(['Wide': 'com.example.hand.Wide']).build()).contains(Diagnostic.MODEL_TOO_WIDE)
    }

    private ClassLoader load(List<GeneratedFile> files = generate(SCHEMA)) {
        new JavaInMemoryCompiler().load(files)
    }

    private static java.lang.reflect.Type elements(java.lang.reflect.Type type) {
        ((ParameterizedType) type).actualTypeArguments[0]
    }

    private static java.lang.reflect.AnnotatedType elementAnnotated(java.lang.reflect.AnnotatedType type) {
        ((java.lang.reflect.AnnotatedParameterizedType) type).annotatedActualTypeArguments[0]
    }

    private static Class raw(java.lang.reflect.Type type) {
        type instanceof ParameterizedType ? (Class) type.rawType : (Class) type
    }

    private List<GeneratedFile> generate(String schema, Options options = options()) {
        generate(options, write('schema.graphqls', schema))
    }

    private List<GeneratedFile> generate(Path schemaFile, Options options) {
        generate(options, schemaFile)
    }

    private List<GeneratedFile> generate(Options options, Path... schemaFiles) {
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schemaFiles).withOutputDirectory(dir.resolve('out')).withOptions(options)
                .build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        assert !result.files().isEmpty()
        result.files()
    }

    private GenerationResult generateResult(String schema, Options options) {
        GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema)).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
    }

    private io.micronaut.graphql.tools.codegen.ir.Ir ir(String schema, Options options) {
        GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema)).withOutputDirectory(dir.resolve('out')).withOptions(options)
                .build().toIr().ir()
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example').typeMappings([Date: 'java.time.LocalDate'])
    }

    private static Options options() {
        base().build()
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }
}
