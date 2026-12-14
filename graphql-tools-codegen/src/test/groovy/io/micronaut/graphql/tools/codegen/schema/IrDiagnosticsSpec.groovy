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
import io.micronaut.graphql.tools.codegen.InputStyle
import io.micronaut.graphql.tools.codegen.Language
import io.micronaut.graphql.tools.codegen.ModelStyle
import io.micronaut.graphql.tools.codegen.NameConstants
import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.codegen.RootContracts
import io.micronaut.graphql.tools.codegen.Origin
import spock.lang.Specification
import spock.lang.Unroll

class IrDiagnosticsSpec extends Specification {

    static final Options OPTIONS = Options.builder().packageName('com.example').build()

    def "an unmapped custom scalar is an error at the scalar, never a silent String"() {
        when:
        def result = build('type Query { when: Date }\n\nscalar Date')

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.UNMAPPED_SCALAR
            severity() == Diagnostic.Severity.ERROR
            origin() == new Origin('schema.graphqls', 3, 1)
            message() == "The custom scalar 'Date' (schema.graphqls:3:1) has no Java class. Map it with the option typeMappings.Date, " +
                    "for example typeMappings.Date=java.time.LocalDate. The generator never falls back to String."
        }
        result.ir().models().empty
        result.hasErrors()
    }

    def "a custom scalar with a mapping is a mapped reference, and a Type.field mapping wins for that field"() {
        when:
        def result = build('type Query { a: Date  b: [Date!] }\nscalar Date',
                OPTIONS.toBuilder().typeMappings(['Date': 'java.time.LocalDate', 'Query.b': 'java.time.Instant']).build())

        then:
        result.diagnostics().empty
        result.ir().scalars()*.className() == ['java.time.LocalDate']
        result.ir().contracts()*.methods().flatten()*.returns() == [
                new io.micronaut.graphql.tools.codegen.ir.shared.TypeRef.Mapped('java.time.LocalDate', true),
                new io.micronaut.graphql.tools.codegen.ir.shared.TypeRef.ListOf(
                        new io.micronaut.graphql.tools.codegen.ir.shared.TypeRef.Mapped('java.time.Instant', false), true)]
    }

    @Unroll
    def "a Java keyword as #what is an error with the element and its location"() {
        when:
        def result = build(schema)

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.RESERVED_NAME
            origin() == new Origin('schema.graphqls', line, column)
            message() == text
        }

        where:
        what                | schema                                                        | line | column | text
        'a field name'      | 'type Query { a: A }\ntype A {\n  class: String\n}'            | 3    | 3      | "The field 'A.class' (schema.graphqls:3:3) cannot be generated: class is a Java keyword. Rename it in the schema, or map it with the option identifierMappings.A.class."
        'an input field'    | 'type Query { a(i: I): String }\ninput I { new: Int }'         | 2    | 11     | "The field 'I.new' (schema.graphqls:2:11) cannot be generated: new is a Java keyword. Rename it in the schema, or map it with the option identifierMappings.I.new."
        'an enum value'     | 'type Query { e: E }\nenum E {\n  A\n  default\n}'            | 4    | 3      | "The enum value 'E.default' (schema.graphqls:4:3) cannot be generated: default is a Java keyword. Rename it in the schema, or map it with the option identifierMappings.E.default."
        'an argument'       | 'type Query {\n  f(int: Int): String\n}'                        | 2    | 5      | "The argument 'Query.f.int' (schema.graphqls:2:5) cannot be generated: int is a Java keyword. Rename it in the schema, or map it with the option identifierMappings.Query.f.int."
        'a root field'      | 'type Query {\n  package: String\n}'                             | 2    | 3      | "The field 'Query.package' (schema.graphqls:2:3) cannot be generated: package is a Java keyword. Rename it in the schema, or map it with the option identifierMappings.Query.package."
    }

    @Unroll
    def "a #language keyword is an error only for that language"() {
        given:
        def schema = 'type Query { q: String }\ntype A {\n  ' + word + ': String\n}'

        when:
        def result = build(schema, OPTIONS.toBuilder().language(language).build())

        then:
        result.diagnostics()*.code() == codes

        where:
        language        | word  | codes
        Language.KOTLIN | 'fun' | [Diagnostic.RESERVED_NAME]
        Language.JAVA   | 'fun' | []
        Language.GROOVY | 'def' | [Diagnostic.RESERVED_NAME]
        Language.JAVA   | 'def' | []
    }

    @Unroll
    def "the field #name clashes with java.lang.Object and names its location"() {
        when:
        def result = build("type Query { q: A }\ntype A {\n  ${name}: Int\n}\ninput B { ${name}: Int }")

        then:
        result.diagnostics()*.code() == [Diagnostic.OBJECT_METHOD_NAME, Diagnostic.OBJECT_METHOD_NAME]
        result.diagnostics()[0].origin() == new Origin('schema.graphqls', 3, 3)
        result.diagnostics()[0].message() == "The field 'A.${name}' (schema.graphqls:3:3) clashes with a method of java.lang.Object: " +
                "a record component cannot be named ${name}. Rename it in the schema, or map it with the option identifierMappings.A.${name}."
        result.diagnostics()[1].origin() == new Origin('schema.graphqls', 5, 11)

        where:
        name << ['clone', 'finalize', 'getClass', 'hashCode', 'notify', 'notifyAll', 'toString', 'wait']
    }

    def "a Java keyword in a type name that a prefix or suffix cannot fix is an error"() {
        when:
        def result = build('type Query { q: enum }\ntype enum { a: Int }')

        then:
        result.diagnostics()*.code() == [Diagnostic.RESERVED_NAME]
        result.diagnostics()[0].origin() == new Origin('schema.graphqls', 2, 1)

        and: 'a suffix fixes it'
        build('type Query { q: enum }\ntype enum { a: Int }', OPTIONS.toBuilder().typeNameSuffix('Type').build()).diagnostics().empty
    }

    def "two schema names that differ only in case collide, and the diagnostic names both elements"() {
        when:
        def result = IrBuilder.fromSources([
                new SchemaSource('a.graphqls', 'type Query { f: Foo  g: foo }\ntype Foo { x: Int }'),
                new SchemaSource('b.graphqls', 'type foo { y: Int }')], OPTIONS)

        then: 'the name constants classes collide too'
        result.diagnostics().size() == 2
        result.diagnostics()[1].message().contains("the class of the name constants of the type 'Foo' (a.graphqls:2:1) generates com.example.names.FooNames and")
        with(result.diagnostics()[0]) {
            code() == Diagnostic.NAME_COLLISION
            origin() == new Origin('b.graphqls', 1, 1)
            message() == "Two schema elements generate classes whose names differ only in case, so they overwrite each other on a " +
                    "case-insensitive file system: the object type 'Foo' (a.graphqls:2:1) generates com.example.model.Foo and the " +
                    "object type 'foo' (b.graphqls:1:1) generates com.example.model.foo. Rename one of them in the schema, or set " +
                    "typeNamePrefix, typeNameSuffix or a package option."
        }
    }

    def "two contracts that the template gives one name are a collision of the same class"() {
        when:
        def result = build('type Query { a: Int  b: Int }', OPTIONS.toBuilder().contractNameTemplate('Same').build())

        then:
        result.diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        result.diagnostics()[0].message().contains("the resolver contract of the field 'Query.a' (schema.graphqls:1:14) and the resolver " +
                "contract of the field 'Query.b' (schema.graphqls:1:22)")
        result.diagnostics()[0].message().startsWith('Two schema elements generate the class com.example.resolver.Same:')
    }

    def "a schema type named like a generated helper class is a collision when the packages are shared"() {
        given:
        def shared = OPTIONS.toBuilder().modelPackage('com.example.all').namesPackage('com.example.all').build()
        def schema = 'type Query { a: GraphQLTypeNames  b: BookNames }\ntype GraphQLTypeNames { x: Int }\ntype Book { x: Int }\ntype BookNames { x: Int }'

        when:
        def result = build(schema, shared)

        then:
        result.diagnostics()*.code() == [Diagnostic.NAME_COLLISION, Diagnostic.NAME_COLLISION]
        result.diagnostics()[0].message() == "Two schema elements generate the class com.example.all.GraphQLTypeNames: the object type " +
                "'GraphQLTypeNames' (schema.graphqls:2:1) and the class of the type name constants. Rename one of them in the " +
                "schema, or set typeNamePrefix, typeNameSuffix or a package option."
        result.diagnostics()[1].message().contains("the object type 'BookNames' (schema.graphqls:4:1) and the class of the name constants of the type 'Book' (schema.graphqls:3:1)")

        and: 'the default packages, or no constants, have no collision'
        build(schema).diagnostics().empty
        build(schema, shared.toBuilder().nameConstants(NameConstants.NONE).build()).diagnostics().empty
        build(schema, shared.toBuilder().nameConstants(NameConstants.TYPES).build()).diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
    }

    def "a type that nothing defines is an error at the field that uses it"() {
        when:
        def result = build('type Query {\n  a(arg: Gone): Missing\n}')

        then:
        result.diagnostics()*.code() == [Diagnostic.UNKNOWN_TYPE, Diagnostic.UNKNOWN_TYPE]
        result.diagnostics()[0].message() == "The type 'Gone' of the argument 'Query.a(arg)' (schema.graphqls:2:5) is not defined in the schema files and has no entry in the option typeMappings."
        result.diagnostics()[1].message() == "The type 'Missing' of the field 'Query.a' (schema.graphqls:2:3) is not defined in the schema files and has no entry in the option typeMappings."
    }

    def "a root type used as a field type is reported, and a mapping lifts it"() {
        given:
        def schema = 'type Query { me: Query }'

        expect:
        build(schema).diagnostics()*.code() == [Diagnostic.ROOT_TYPE_REFERENCE]
        build(schema, OPTIONS.toBuilder().typeMappings(['Query': 'com.example.Root']).build()).diagnostics().empty
    }

    def "an entry of typeMappings or interfaceTypes that names nothing is a warning that names the option"() {
        when:
        def result = build('type Query { a: String }\nenum E { A }',
                OPTIONS.toBuilder().typeMappings(['Nope': 'a.B', 'Query.nope': 'a.C', 'Query.a': 'a.D']).interfaceTypes(['Nope', 'E']).build())

        then:
        result.diagnostics()*.code() == [Diagnostic.UNUSED_TYPE_MAPPING, Diagnostic.UNUSED_TYPE_MAPPING,
                                         Diagnostic.UNUSED_INTERFACE_TYPE, Diagnostic.UNUSED_INTERFACE_TYPE]
        result.diagnostics()*.optionName() == ['typeMappings.Nope', 'typeMappings.Query.nope', 'interfaceTypes.0', 'interfaceTypes.1']
        result.diagnostics().every { it.severity() == Diagnostic.Severity.WARNING }
        !result.hasErrors()
        result.ir().contracts().size() == 1
    }

    def "a mapping that gives a type that no file defines is used, not unused"() {
        expect:
        build('type Query { when: Long }', OPTIONS.toBuilder().typeMappings(['Long': 'java.lang.Long']).build()).diagnostics().empty
        build('type Query { when: [Long] }', OPTIONS.toBuilder().typeMappings(['Query.when': 'java.lang.Long']).build()).diagnostics().empty
    }

    def "a Groovy or Kotlin keyword as a type name is an error for that language"() {
        expect:
        build('type Query { q: def }\ntype def { a: Int }', OPTIONS.toBuilder().language(Language.GROOVY).build()).diagnostics()*.code() ==
                [Diagnostic.RESERVED_NAME]
        build('type Query { q: fun }\ntype fun { a: Int }', OPTIONS.toBuilder().language(Language.KOTLIN).build()).diagnostics()[0].message().contains('is a Kotlin keyword')
        build('type Query { q: def }\ntype def { a: Int }').diagnostics().empty
    }

    def "the unused mappings are reported in key order, whatever the order of the map"() {
        given:
        def forward = new LinkedHashMap([ZZ: 'a.Z', AA: 'a.A'])
        def backward = new LinkedHashMap([AA: 'a.A', ZZ: 'a.Z'])

        expect:
        forward == backward
        build('type Query { q: Int }', OPTIONS.toBuilder().typeMappings(forward).build()).diagnostics()*.optionName() == ['typeMappings.AA', 'typeMappings.ZZ']
        build('type Query { q: Int }', OPTIONS.toBuilder().typeMappings(backward).build()).diagnostics()*.optionName() == ['typeMappings.AA', 'typeMappings.ZZ']
    }

    def "a root operation that names a type that is not an object is an error"() {
        when:
        def result = build('schema { query: Q }\nenum Q { A }')

        then:
        result.diagnostics()*.code() == [Diagnostic.UNKNOWN_TYPE]
        result.diagnostics()[0].message() == "The query root type 'Q' at schema.graphqls:1:10 is not an object type of the schema files."
    }

    def "every problem is reported in one run, in schema order"() {
        when:
        def result = build('scalar A\nscalar B\ntype Query { class: String  hashCode: Int }')

        then:
        result.diagnostics()*.code() == [Diagnostic.UNMAPPED_SCALAR, Diagnostic.UNMAPPED_SCALAR, Diagnostic.RESERVED_NAME,
                                         Diagnostic.OBJECT_METHOD_NAME]
        result.diagnostics()*.origin()*.line() == [1, 2, 3, 3]
    }

    def "invalid options are reported with the diagnostics of the schema, and the lowering waits"() {
        when:
        def result = build('type Query { a: Unknown }', Options.builder().build())

        then:
        result.diagnostics()*.code() == [Diagnostic.MISSING_OPTION]
        result.ir().contracts().empty
    }

    def "an object type that implements an object type is an error at the type"() {
        when:
        def result = build('type Query { a: A }\ntype B { x: Int }\ntype A implements B { x: Int }')

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.INVALID_IMPLEMENTS
            origin() == new Origin('schema.graphqls', 3, 1)
            message() == "The object type 'A' (schema.graphqls:3:1) implements 'B', which is an object type, not an interface. " +
                    "Only an interface can be implemented."
        }
        result.hasErrors()
    }

    def "an interface that implements an enum is an error at the interface"() {
        when:
        def result = build('type Query { a: Int }\nenum E { A }\ninterface I implements E { x: Int }')

        then:
        result.diagnostics()*.code() == [Diagnostic.INVALID_IMPLEMENTS]
        result.diagnostics()[0].origin() == new Origin('schema.graphqls', 3, 1)
        result.diagnostics()[0].message() == "The interface type 'I' (schema.graphqls:3:1) implements 'E', which is an enum type, " +
                "not an interface. Only an interface can be implemented."
    }

    @Unroll
    def "a union member that is #what is an error at the union"() {
        when:
        def result = build("type Query { u: U }\nunion U = A | M\ntype A { x: Int }\n" + member,
                OPTIONS.toBuilder().typeMappings(what == 'a scalar' ? ['M': 'java.lang.String'] : [:]).build())

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.INVALID_UNION_MEMBER
            origin() == new Origin('schema.graphqls', 2, 1)
            message() == "The union 'U' (schema.graphqls:2:1) lists the member 'M', which is ${what}, not an object type. " +
                    "A union has object types as members."
        }

        where:
        what               | member
        'an interface type' | 'interface M { x: Int }'
        'an enum type'      | 'enum M { X }'
        'an input type'     | 'input M { x: Int }'
        'a scalar'          | 'scalar M'
    }

    @Unroll
    def "the name #name cannot be a generated type name in #language"() {
        when:
        def result = build("type Query { a: ${name} }\ntype ${name} {\n  x: Int\n}",
                OPTIONS.toBuilder().language(language).build())

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.RESERVED_NAME
            origin() == new Origin('schema.graphqls', 2, 1)
            message() == "The object type '${name}' (schema.graphqls:2:1) cannot be generated as the class ${name}: it is a " +
                    "${reason}. Rename it in the schema or set typeNamePrefix or typeNameSuffix."
        }

        where:
        [name, language] << [['record', 'var', 'sealed', 'permits', 'yield'], Language.values().toList()].combinations()
        reason = name == 'var' && language == Language.KOTLIN ? 'Kotlin keyword' : 'Java restricted type name'
    }

    @Unroll
    def "the accessors of a bean-shaped #kind follow the rules of #language"() {
        given:
        def options = OPTIONS.toBuilder().language(language).modelStyle(ModelStyle.BEAN).inputStyle(InputStyle.BEAN).build()

        when:
        def result = build("type Query { q: Int }\n${kind} T { aB: Int AB: Int Class: Int }", options)

        then:
        result.diagnostics()*.code().sort() == codes.sort()

        where:
        kind        | language        | codes
        'type'      | Language.JAVA   | [Diagnostic.NAME_COLLISION, Diagnostic.OBJECT_METHOD_NAME]
        'interface' | Language.JAVA   | [Diagnostic.NAME_COLLISION, Diagnostic.OBJECT_METHOD_NAME]
        'input'     | Language.JAVA   | [Diagnostic.NAME_COLLISION, Diagnostic.OBJECT_METHOD_NAME]
        'type'      | Language.KOTLIN | [Diagnostic.NAME_COLLISION]
        'interface' | Language.KOTLIN | [Diagnostic.NAME_COLLISION]
        'input'     | Language.KOTLIN | [Diagnostic.NAME_COLLISION]
        // Groovy reports Class for its property name, the keyword class, and is not checked for accessor collisions
        'type'      | Language.GROOVY | [Diagnostic.RESERVED_NAME]
        'interface' | Language.GROOVY | [Diagnostic.RESERVED_NAME]
        'input'     | Language.GROOVY | [Diagnostic.RESERVED_NAME]
    }

    // name and Name both generate the constant NAME, which name-collision reports; only the accessor diagnostics are asserted here
    def "a Java record interface with fields that differ only in the case of the first letter has no accessor diagnostic"() {
        given:
        def options = OPTIONS.toBuilder().language(Language.JAVA).modelStyle(ModelStyle.RECORD).build()

        expect:
        build("type Query { q: T }\ninterface N { name: String Name: String }\ntype T implements N { name: String Name: String }", options)
                .diagnostics().findAll { it.message().contains('accessor') }.isEmpty()
    }

    @Unroll
    def "Groovy has no accessor check: #fields in a model and an input has no accessor diagnostic"() {
        given:
        def options = OPTIONS.toBuilder().language(Language.GROOVY)
                .directiveAnnotations([admin: 'javax.annotation.processing.SupportedOptions("ADMIN")']).build()

        expect:
        build("directive @admin on FIELD_DEFINITION | INPUT_FIELD_DEFINITION\ntype Query { q(i: I): T }\ninput I { ${fields} }\n" +
                "type T { ${fields} }", options).diagnostics().findAll { it.message().contains('accessor') }.isEmpty()

        where:
        fields << ['name: Int Name: Int', 'aB: Int AB: Int', 'aB: Int @admin AB: Int', 'AB1: Int @admin aB1: Int']
    }

    def "a guarded Groovy field that becomes the property of another field is a name-collision naming the property"() {
        given:
        def options = OPTIONS.toBuilder().language(Language.GROOVY).nameConstants(NameConstants.NONE)
                .directiveAnnotations([admin: 'javax.annotation.processing.SupportedOptions("ADMIN")']).build()

        when:
        def result = build("directive @admin on FIELD_DEFINITION\ntype Query { q: T }\ntype T {\n  ABc: Int @admin\n  aBc: Int\n}", options)

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.NAME_COLLISION
            severity() == Diagnostic.Severity.ERROR
            origin() == new Origin('schema.graphqls', 5, 3)
            message() == "The fields 'ABc' and 'aBc' of 'T' (schema.graphqls:3:1) both generate the Groovy property aBc. " +
                    "The guarded field 'ABc' is written as the property of its getter getABc. " +
                    "Rename it in the schema, or map it with the option identifierMappings.T.aBc."
        }
    }

    def "a guarded Groovy field that inherits its guard from an interface follows the same rule, and an unguarded pair is not reported"() {
        given:
        def options = OPTIONS.toBuilder().language(Language.GROOVY).nameConstants(NameConstants.NONE)
                .directiveAnnotations([admin: 'javax.annotation.processing.SupportedOptions("ADMIN")']).build()

        expect:
        build("directive @admin on FIELD_DEFINITION\ntype Query { q: T }\ninterface N { ABc: Int @admin }\n" +
                "type T implements N { ABc: Int aBc: Int }", options).diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        build("type Query { q: T }\ntype T { ABc: Int aBc: Int }", options).diagnostics().findAll { it.isError() }.empty
    }

    def "with the default nameConstants the pair is still the name-collision of the constant, reported once"() {
        given:
        def options = OPTIONS.toBuilder().language(Language.GROOVY)
                .directiveAnnotations([admin: 'javax.annotation.processing.SupportedOptions("ADMIN")']).build()

        when:
        def result = build("directive @admin on FIELD_DEFINITION\ntype Query { q: T }\ntype T {\n  ABc: Int @admin\n  aBc: Int\n}", options)

        then:
        result.diagnostics()*.code() == [Diagnostic.NAME_COLLISION]
        result.diagnostics()[0].message().contains('the constant A_BC')
        !result.diagnostics()[0].message().contains('Groovy property')
    }

    def "record-shaped Java types may have fields whose bean accessors would clash"() {
        expect:
        build('type Query { q: Int }\ntype T { aB: Int AB: Int Class: Int }\ninput I { aB: Int AB: Int Class: Int }', OPTIONS)
                .diagnostics().empty
    }

    def "a restricted type name that a prefix turns into another name is allowed"() {
        expect:
        build('type Query { a: record }\ntype record { x: Int }', OPTIONS.toBuilder().typeNamePrefix('Gql').build()).diagnostics().empty
    }

    def "the root fields are validated when rootContracts is NONE"() {
        when:
        def result = build('type Query {\n  class: String\n  b(i: Unknown): Int\n  hashCode: Int\n}',
                OPTIONS.toBuilder().rootContracts(RootContracts.NONE).build())

        then:
        result.diagnostics()*.code() == [Diagnostic.RESERVED_NAME, Diagnostic.UNKNOWN_TYPE,
                                         Diagnostic.OBJECT_METHOD_NAME]
        result.diagnostics()*.origin()*.line() == [2, 3, 4]
        result.diagnostics()[0].message() ==
                "The field 'Query.class' (schema.graphqls:2:3) cannot be generated: class is a Java keyword. " +
                "Rename it in the schema, or map it with the option identifierMappings.Query.class."
        result.ir().contracts().empty
    }

    def "a valid schema with rootContracts NONE reports nothing and has no contract"() {
        when:
        def result = build('type Query { a: String }', OPTIONS.toBuilder().rootContracts(RootContracts.NONE).build())

        then:
        result.diagnostics().empty
        result.ir().contracts().empty
    }

    @Unroll
    def "a contract name template #template that resolves to #resolved is an error at the field"() {
        when:
        def result = build('type Query {\n  query: String\n}', OPTIONS.toBuilder().contractNameTemplate(template).build())

        then:
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.RESERVED_CONTRACT_NAME
            origin() == new Origin('schema.graphqls', 2, 3)
            message() == "The option contractNameTemplate '${template}' names the resolver contract of the field 'Query.query' " +
                    "(schema.graphqls:2:3) '${resolved}', which is the name of a root type. " +
                    "Add text around the placeholders, for example {Field}{Operation}Resolver."
        }

        where:
        template      | resolved
        '{Operation}' | 'Query'
        '{Field}'     | 'Query'
        'Query'       | 'Query'
    }

    def "a contract name template that resolves to a Java restricted type name is an error"() {
        when:
        def result = build('type Query { a: String }', OPTIONS.toBuilder().contractNameTemplate('record').build())

        then:
        result.diagnostics()*.code() == [Diagnostic.RESERVED_NAME]
        result.diagnostics()[0].message() == "The option contractNameTemplate 'record' names the resolver contract of the field " +
                "'Query.a' (schema.graphqls:1:14) 'record', which is a Java restricted type name."
    }

    private static IrResult build(String schema, Options options = OPTIONS) {
        IrBuilder.fromSources([new SchemaSource('schema.graphqls', schema)], options)
    }
}
