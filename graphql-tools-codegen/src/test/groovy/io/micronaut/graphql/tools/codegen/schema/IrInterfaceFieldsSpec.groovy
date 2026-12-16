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
import io.micronaut.graphql.tools.codegen.Language
import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.codegen.Origin
import io.micronaut.graphql.tools.codegen.TypeContracts
import io.micronaut.graphql.tools.codegen.ir.IrSnapshot
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef
import spock.lang.Specification

/**
 * The rules for the fields that implement an interface field: a list that an object narrows keeps the element type of the
 * interface (Java generics are invariant), and a non-null {@code Int}, {@code Float} or {@code Boolean} that implements a reference
 * return type it can satisfy stays boxed (a primitive return cannot override a reference type).
 */
class IrInterfaceFieldsSpec extends Specification {

    static final Options OPTIONS = Options.builder().packageName('com.example').build()

    static final String NODES = '''
type Query { node: Node }
interface Node { id: ID! children: [Node!]! }
type Folder implements Node { id: ID! children: [Folder!]! }
'''

    def "a list that an object narrows keeps the element type of the interface, and a warning says so"() {
        when:
        def result = build(NODES)

        then:
        !result.hasErrors()
        text(field(result, 'Folder', 'children').type()) == '[Node!]!'
        text(field(result, 'Node', 'children').type()) == '[Node!]!'
        result.diagnostics().size() == 1
        with(result.diagnostics()[0]) {
            code() == Diagnostic.NARROWED_LIST_FIELD
            severity() == Diagnostic.Severity.WARNING
            origin() == new Origin('schema.graphqls', 4, 39)
            message() == "The field 'Folder.children' (schema.graphqls:4:39) narrows the list element type 'Node' of the field " +
                    "'Node.children' to 'Folder'. Java generics are invariant, so the generated type keeps the list of the interface, " +
                    "with the element type 'Node'; the schema still returns the narrower objects."
        }
    }

    def "the nullability of the object stays when the list is widened: #own against #declared"() {
        when:
        def result = build("type Query { n: Node }\ninterface Node { items: $declared }\ntype Folder implements Node { items: $own }")

        then:
        !result.hasErrors()
        text(field(result, 'Folder', 'items').type()) == expected
        result.diagnostics()*.code() == [Diagnostic.NARROWED_LIST_FIELD]

        where:
        declared      | own            | expected
        '[Node!]!'    | '[Folder!]!'   | '[Node!]!'
        '[Node]'      | '[Folder!]!'   | '[Node!]!'
        '[Node!]!'    | '[Folder]'     | '[Node]'
        '[Node]'      | '[Folder!]'    | '[Node!]'
        '[[Node!]!]!' | '[[Folder!]!]!' | '[[Node!]!]!'
        '[[Node]]'    | '[[Folder!]!]!' | '[[Node!]!]!'
    }

    def "a list with the same element type, and a single value that is narrowed, are left alone"() {
        when:
        def result = build('''
type Query { n: Node }
interface Node { id: ID! parent: Node tags: [String!]! siblings: [Node!]! }
type Folder implements Node { id: ID! parent: Folder tags: [String!]! siblings: [Node!]! }
''')

        then:
        result.diagnostics().empty
        text(field(result, 'Folder', 'parent').type()) == 'Folder'
        text(field(result, 'Folder', 'siblings').type()) == '[Node!]!'
    }

    def "an interface that narrows the list of an interface it implements is widened, and so is an object that implements both"() {
        when:
        def result = build('''
type Query { a: A }
interface A { items: [A!]! }
interface B implements A { items: [B!]! }
type C implements A & B { items: [C!]! }
''')

        then:
        !result.hasErrors()
        text(field(result, 'B', 'items').type()) == '[A!]!'
        text(field(result, 'C', 'items').type()) == '[A!]!'
        result.diagnostics()*.code() == [Diagnostic.NARROWED_LIST_FIELD, Diagnostic.NARROWED_LIST_FIELD]
    }

    def "an interface mapped to an external class is not a generated field parent"() {
        when:
        def result = build('''
type Query { value: Generated }
interface Mapped { items: [Mapped!]! }
interface Generated implements Mapped { items: [Generated!]! }
''', OPTIONS.toBuilder().typeMappings([Mapped: 'org.example.ExternalMapped']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
        result.ir().abstractTypes().find { it.names().sdlName() == 'Generated' }.implemented().empty
        text(field(result, 'Generated', 'items').type()) == '[Generated!]!'
    }

    def "an object type that interfaceTypes selects is widened like a model"() {
        when:
        def result = build(NODES, OPTIONS.toBuilder().interfaceTypes(['Folder']).build())

        then:
        !result.hasErrors()
        result.ir().models().empty
        text(result.ir().abstractTypes().find { it.names().sdlName() == 'Folder' }.fields()[1].type()) == '[Node!]!'
    }

    def "two interfaces that declare a list with different element types are an error at the field that implements both"() {
        when:
        def result = build('''
type Query { a: A }
interface A { items: [A!]! }
interface B { items: [B!]! }
type C implements A & B { items: [C!]! }
''')

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
        with(result.diagnostics()[0]) {
            origin() == new Origin('schema.graphqls', 5, 27)
            message() == "The field 'C.items' (schema.graphqls:5:27) implements the field 'A.items' and the field 'B.items', which " +
                    "differ in a list element type. No single Java generic list type implements both. Give the two interface fields the " +
                    "same list element type."
        }
    }

    def "equivalent mapped list element types do not conflict, but different mapped classes do"() {
        given:
        String schema = '''
type Query { value: Item }
interface A { items: [Int!]! }
interface B { items: [Int!]! }
type Item implements A & B { items: [Int!]! }
'''

        when:
        def equivalent = build(schema, OPTIONS.toBuilder().typeMappings(['B.items': 'java.lang.Integer']).build())
        def different = build(schema, OPTIONS.toBuilder().typeMappings(['B.items': 'java.lang.Long']).build())

        then:
        !equivalent.hasErrors()
        equivalent.diagnostics().empty
        different.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
    }

    def "mapped list scalar types stay invariant in #language for #coordinate"() {
        when:
        def result = build('''
type Query { item: Item }
interface Node { items: [Int] }
type Item implements Node { items: [Int] }
''', OPTIONS.toBuilder().language(language).typeMappings([(coordinate): mappedClass]).build())

        then:
        result.hasErrors() == conflict
        result.diagnostics()*.code() == (conflict ? [Diagnostic.INTERFACE_FIELD_CONFLICT] : [])

        where:
        language        | coordinate   | mappedClass         | conflict
        Language.JAVA   | 'Item.items' | 'java.lang.Long'    | true
        Language.JAVA   | 'Node.items' | 'java.lang.Long'    | true
        Language.JAVA   | 'Item.items' | 'java.lang.Integer' | false
        Language.JAVA   | 'Node.items' | 'java.lang.Integer' | false
        Language.KOTLIN | 'Item.items' | 'java.lang.Long'    | true
        Language.KOTLIN | 'Node.items' | 'java.lang.Long'    | true
        Language.KOTLIN | 'Item.items' | 'java.lang.Integer' | false
        Language.KOTLIN | 'Node.items' | 'java.lang.Integer' | false
        Language.GROOVY | 'Item.items' | 'java.lang.Long'    | true
        Language.GROOVY | 'Node.items' | 'java.lang.Long'    | true
        Language.GROOVY | 'Item.items' | 'java.lang.Integer' | false
        Language.GROOVY | 'Node.items' | 'java.lang.Integer' | false
    }

    def "a String field can covariantly implement an interface field mapped to CharSequence"() {
        when:
        def result = build('''
type Query { item: Item }
interface Node { value: String }
type Item implements Node { value: String! }
''', OPTIONS.toBuilder().typeMappings(['Node.value': 'java.lang.CharSequence']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
        text(field(result, 'Item', 'value').type()) == 'String!'
    }

    def "a String field cannot implement an unrelated mapped final class"() {
        when:
        def result = build('type Query { item: Item }\ninterface Node { value: String }\ntype Item implements Node { value: String! }',
                OPTIONS.toBuilder().typeMappings(['Node.value': 'java.util.UUID']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
    }

    def "incompatible platform mappings are diagnosed in #language"() {
        when:
        def result = build('type Query { item: Item }\ninterface Node { value: String }\ntype Item implements Node { value: String }',
                OPTIONS.toBuilder().language(language).typeMappings(['Node.value': 'java.util.Date', 'Item.value': 'java.util.UUID']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
        result.diagnostics()[0].message().contains('Item.value')

        where:
        language << [Language.JAVA, Language.KOTLIN, Language.GROOVY]
    }

    def "Kotlin wrapper mappings use Kotlin property types"() {
        when:
        def result = build('type Query { item: Item }\ninterface Node { value: Int! }\ntype Item implements Node { value: Int! }',
                OPTIONS.toBuilder().language(Language.KOTLIN).typeMappings(['Item.value': 'java.lang.Integer']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
    }

    def "Kotlin mapped aliases remain compatible when #coordinate is mapped"() {
        when:
        def result = build('type Query { item: Item }\ninterface Node { value: String }\ntype Item implements Node { value: String! }',
                OPTIONS.toBuilder().language(Language.KOTLIN).typeMappings([(coordinate): 'example.Text']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty

        where:
        coordinate << ['Node.value', 'Item.value']
    }

    def "Kotlin's emitted String type matches a built-in String in list elements"() {
        when:
        def result = build('type Query { item: Item }\ninterface Node { items: [String!] }\ntype Item implements Node { items: [String!]! }',
                OPTIONS.toBuilder().language(Language.KOTLIN).typeMappings(['Node.items': 'kotlin.String']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
    }

    def "known Kotlin parent return conflicts are not hidden by an unknown child alias: #parents"() {
        when:
        def result = build("""
type Query { item: Item }
interface IntegerParent { value: Int }
interface LongParent { value: Int }
type Item implements $parents { value: Int }
""", OPTIONS.toBuilder().language(Language.KOTLIN).typeMappings([
                'IntegerParent.value': 'java.lang.Integer', 'LongParent.value': 'java.lang.Long',
                'Item.value': 'example.Alias']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]

        where:
        parents << ['IntegerParent & LongParent', 'LongParent & IntegerParent']
    }

    def "known Kotlin list conflicts are checked alongside unknown aliases: #parents"() {
        when:
        def result = build("""
type Query { item: Item }
interface AliasParent { items: [Int] }
interface BoxedParent { items: [Int] }
interface LongParent { items: [Int] }
type Item implements $parents { items: [Int] }
""", OPTIONS.toBuilder().language(Language.KOTLIN).typeMappings([
                'AliasParent.items': 'example.Alias', 'BoxedParent.items': 'java.lang.Integer',
                'LongParent.items': 'java.lang.Long', 'Item.items': 'example.Alias']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]

        where:
        parents << ['AliasParent & BoxedParent & LongParent', 'BoxedParent & LongParent & AliasParent']
    }

    def "a Java wrapper mapping cannot implement a primitive interface accessor"() {
        when:
        def result = build('type Query { item: Item }\ninterface Node { value: Int! }\ntype Item implements Node { value: Int! }',
                OPTIONS.toBuilder().typeMappings(['Item.value': 'java.lang.Integer']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
    }

    def "argument fields do not participate in accessor compatibility"() {
        when:
        def result = build('''
type Query { item: Item }
interface Node { value(flag: Boolean): String }
type Item implements Node { value(flag: Boolean): String }
''', OPTIONS.toBuilder().typeMappings(['Node.value': 'java.util.UUID']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
        text(field(result, 'Item', 'value').type()) == 'String'
    }

    def "an interface resolver field moved to a contract is not treated as an accessor"() {
        when:
        def result = build('''
type Query { item: Item }
interface Node { value: String }
type Item implements Node { value: String }
''', OPTIONS.toBuilder().interfaceContracts(true).typeContracts(TypeContracts.PER_TYPE).resolverFields(['Node.value'])
                .typeMappings(['Node.value': 'java.util.UUID']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
        result.ir().abstractTypes().find { it.names().sdlName() == 'Node' }.fields().empty
        result.ir().models().find { it.names().sdlName() == 'Item' }.fields().empty
    }

    def "an incompatible mapped accessor is diagnosed for either parent order: #parents"() {
        when:
        def result = build("""
type Query { item: Item }
interface A { value: Int }
interface B { value: Int }
type Item implements $parents { value: Int }
""", OPTIONS.toBuilder().typeMappings(['A.value': 'java.lang.Integer', 'Item.value': 'java.lang.Long']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
        result.diagnostics()[0].message().contains('Item.value')

        where:
        parents << ['A & B', 'B & A']
    }

    def "a mapped accessor compatible with both parent orders is accepted: #parents"() {
        when:
        def result = build("""
type Query { item: Item }
interface A { value: Int }
interface B { value: Int }
type Item implements $parents { value: Int }
""", OPTIONS.toBuilder().typeMappings(['A.value': 'java.lang.Integer', 'Item.value': 'java.lang.Integer']).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty

        where:
        parents << ['A & B', 'B & A']
    }

    def "a non-null #scalar that implements a nullable one stays boxed"() {
        when:
        def result = build("type Query { n: Node }\ninterface Node { value: $scalar }\ntype Item implements Node { value: $scalar! }")

        then:
        result.diagnostics().empty
        field(result, 'Item', 'value').boxed()
        text(field(result, 'Item', 'value').type()) == "$scalar!"
        !field(result, 'Node', 'value').boxed()

        where:
        scalar << ['Int', 'Float', 'Boolean']
    }

    def "an interface #interfaceType mapped to #wrapper boxes non-null #scalar"() {
        when:
        def result = build("type Query { n: Node }\ninterface Node { value: $interfaceType }\ntype Item implements Node { value: $scalar! }",
                OPTIONS.toBuilder().typeMappings(['Node.value': wrapper]).build())

        then:
        !result.hasErrors()
        result.diagnostics().empty
        field(result, 'Item', 'value').boxed()
        text(field(result, 'Item', 'value').type()) == "$scalar!"

        where:
        scalar    | wrapper             | interfaceType
        'Int'     | 'java.lang.Integer'  | 'Int'
        'Int'     | 'java.lang.Integer'  | 'Int!'
        'Float'   | 'java.lang.Double'   | 'Float'
        'Float'   | 'java.lang.Double'   | 'Float!'
        'Boolean' | 'java.lang.Boolean'  | 'Boolean'
        'Boolean' | 'java.lang.Boolean'  | 'Boolean!'
    }

    def "an incompatible mapped interface scalar reports a field conflict"() {
        when:
        def result = build('type Query { n: Node }\ninterface Node { value: Int }\ntype Item implements Node { value: Int! }',
                OPTIONS.toBuilder().typeMappings(['Node.value': 'java.lang.Long']).build())

        then:
        result.hasErrors()
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
        result.diagnostics()[0].origin() == new Origin('schema.graphqls', 3, 29)
        result.diagnostics()[0].message().contains('Item.value')
        result.diagnostics()[0].message().contains("emits 'int'")
        result.diagnostics()[0].message().contains("emitted as 'java.lang.Long'")
        result.diagnostics()[0].message().contains('typeMappings.Node.value')
    }

    def "a scalar is boxed only when an implemented interface declares it nullable"() {
        when:
        def result = build('''
type Query { n: Node }
interface Node { a: Int b: Int! c: Int d: String e: Int! }
type Item implements Node { a: Int b: Int! c: Int! d: String! e: Int! }
type Plain { a: Int! }
''')

        then:
        result.diagnostics().empty
        ['a', 'b', 'c', 'd', 'e'].collect { field(result, 'Item', it).boxed() } == [false, false, true, false, false]
        !field(result, 'Plain', 'a').boxed()
    }

    def "the boxed representation is passed down an interface chain"() {
        when:
        def result = build('''
type Query { a: A }
interface A { n: Int }
interface B implements A { n: Int! }
type C implements A & B { n: Int! }
''')

        then:
        result.diagnostics().empty
        field(result, 'B', 'n').boxed()
        field(result, 'C', 'n').boxed()
        !field(result, 'A', 'n').boxed()
    }

    def "a primitive and a boxed requirement from two interfaces are an error"() {
        when:
        def result = build('''
type Query { a: A }
interface A { n: Int }
interface B { n: Int! }
type C implements A & B { n: Int! }
''')

        then:
        result.diagnostics()*.code() == [Diagnostic.INTERFACE_FIELD_CONFLICT]
        result.diagnostics()[0].message().contains('The emitted return types must be compatible.')
    }

    def "the IR text marks a boxed field and prints no mark for any other"() {
        when:
        def snapshot = IrSnapshot.print(build(
                'type Query { n: Node }\ninterface Node { value: Int }\ntype Item implements Node { value: Int! other: Int! }').ir())

        then:
        snapshot.contains('  field value: Int! boxed @ schema.graphqls:3:29\n')
        snapshot.contains('  field other: Int! @ schema.graphqls:3:41\n')
    }

    private static Object field(IrResult result, String type, String name) {
        def ir = result.ir()
        def owner = ir.models().find { it.names().sdlName() == type } ?: ir.abstractTypes().find { it.names().sdlName() == type }
        owner.fields().find { it.sdlName() == name }
    }

    private static String text(TypeRef type) {
        String suffix = type.nullable ? '' : '!'
        if (type instanceof TypeRef.ListOf) {
            return "[${text(type.element())}]$suffix"
        }
        String name = type instanceof TypeRef.Reference ? type.target().sdlName() :
                type instanceof TypeRef.Mapped ? type.className() : type.scalar().name().toLowerCase().capitalize().replace('Id', 'ID')
        name + suffix
    }

    private static IrResult build(String schema, Options options = OPTIONS) {
        IrBuilder.fromSources([new SchemaSource('schema.graphqls', schema)], options)
    }
}
