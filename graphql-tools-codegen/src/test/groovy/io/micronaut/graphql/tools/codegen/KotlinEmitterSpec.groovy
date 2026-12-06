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

import io.micronaut.graphql.tools.codegen.golden.Determinism
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.KotlinInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.util.regex.Pattern

/**
 * The Kotlin emitter on one schema that has every server artifact, with the golden snapshots of each option that changes the shape and
 * kotlinc compiling every snapshot.
 */
class KotlinEmitterSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''"""
A colour of a thing.
Ends a comment with */ and names a tag @see here.
"""
enum Color {
  "The red one"
  RED
  GREEN @deprecated(reason: "Use RED")
  BLUE @deprecated
}

interface Node {
  id: ID!
}

"A node with a name."
interface Named implements Node {
  id: ID!
  "The display name."
  name: String!
  nickname: String
  children: [Node!]!
  oldName: String @deprecated(reason: "Use name. Not <b>this</b> & not @that.")
  count: Int
  "Has an argument, so a type contract resolves it."
  related(first: Int): [Node!]!
}

union SearchResult = Product | Folder

"A thing for sale."
type Product implements Node & Named {
  id: ID!
  name: String!
  nickname: String
  children: [Folder!]!
  oldName: String
  count: Int!
  price: Float!
  inStock: Boolean!
  color: Color
  tags: [String!]
  matrix: [[Int]!]
  related(first: Int): [Node!]!
  summary: String
}

type Folder implements Node {
  id: ID!
}

type Empty {
  note: String
}

"Fields of a new product."
input ProductInput {
  "The name."
  name: String!
  nickname: String
  count: Int! = 1
  price: Float
  color: Color
  tags: [String!]
  matrix: [[Int]]
  parent: ProductInput
}

type Query {
  "Finds a product."
  product(id: ID!, language: String): Product
  products(first: Int!, after: String, ids: [ID!], tags: [String]): [Product!]!
  version: Int!
  ratio(scale: Float, strict: Boolean!): Float
  search(text: String!): [SearchResult!]!
  node(id: ID!): Node
}

type Mutation {
  addProduct(input: ProductInput!): Product!
  oldAdd(name: String!): Product @deprecated(reason: "Use addProduct.")
}

type Subscription {
  productAdded(color: Color): Product!
  ticks: [Int]
}
'''

    def "the server output matches the golden snapshot and compiles with kotlinc"() {
        given:
        def files = emit('kotlin-server', options())

        expect:
        files.every { it.path().endsWith('.kt') }
        files.findAll { it.path().endsWith('package-info.kt') }.empty
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "the output is identical for every order of the schema files"() {
        given:
        def first = write('a.graphqls', 'type Query { a: Alpha }\ntype Alpha { id: ID! }\n')
        def second = write('b.graphqls', 'extend type Query { b: Beta }\ntype Beta { id: ID! }\n')

        expect:
        Determinism.assertDeterministic([first, second]) { order ->
            GraphQLCodeGenerator.builder().withSchemaFiles(*order).withOutputDirectory(dir.resolve('out')).withOptions(options()).build()
                    .generate().files()
        }
    }

    static final String CONTRACTS = '''directive @slow on FIELD_DEFINITION

type Book {
  id: ID!
  title: String!
  reviews(first: Int): [Review!]!
  editors(first: Int): [String]
  rating(scale: Int!): Int
}

type Review {
  stars: Int!
}

type Query {
  book(id: ID!): Book
  books(first: Int): [Book!]!
  version: Int!
  note: String @slow
}

type Subscription {
  ticks: Int!
}
'''

    static final String SCALARS = '''scalar Long
scalar Instant
scalar Money
scalar Blob

type Account {
  id: ID!
  balance: Long!
  opened: Instant
  fee: Money
  fees: [Money!]!
  raw: Blob
}

input Transfer {
  amount: Long!
  at: Instant
}

type Query {
  account(id: ID!, since: Instant): Account
  total: Long
}
'''

    static final String ANNOTATED = '''directive @tagged(label: String!) on FIELD_DEFINITION | OBJECT | ENUM | INPUT_OBJECT | INTERFACE | UNION

interface Node @tagged(label: "n") {
  id: ID! @tagged(label: "id")
}

type Item implements Node @tagged(label: "item") {
  id: ID! @tagged(label: "item-id")
  name: String @tagged(label: "name")
  old: Int @deprecated(reason: "Use name.")
}

type Query {
  item: Item @tagged(label: "q\\"uote")
}
'''

    @Unroll
    def "sibling interfaces at one level never hide each other's mapped annotation on the #style property"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION

interface A { f: String @secured(role: "A") g: String @secured(role: "S") h: String @secured(role: "S") }
interface B { f: String @secured(role: "B") g: String @secured(role: "S") }
interface C { h: String @secured(role: "S") }
type T implements A & B & C { f: String g: String h: String }
type Query { t: T }
'''
        def options = contractOptions().modelStyle(style).directiveAnnotations([secured: 'com.example.Secured("{{role}}")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def t = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options).find { it.path() == 'com/example/model/T.kt' }.content()

        expect:
        !result.hasErrors()
        t =~ /(?s)@get:Secured\("A"\)\s+@get:Secured\("B"\)\s+override (val|var) f/
        t.count('@get:Secured("S")') == 2
        t =~ /(?s)@get:Secured\("S"\)\s+override (val|var) g/
        t =~ /(?s)@get:Secured\("S"\)\s+override (val|var) h/

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "across levels of a parent chain the nearest annotation wins, and a diamond keeps the nearer one"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION

interface Base { f: String @secured(role: "BASE") }
interface Mid implements Base { f: String @secured(role: "MID") }
interface Side implements Base { f: String }
type T implements Mid & Side { f: String }
type Query { t: T }
'''
        def options = contractOptions().directiveAnnotations([secured: 'com.example.Secured("{{role}}")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def t = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options).find { it.path() == 'com/example/model/T.kt' }.content()

        expect:
        !result.hasErrors()
        t.contains('@get:Secured("MID")')
        !t.contains('"BASE"')
    }

    def "a type listing a parent and its ancestor takes the nearest annotation once"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION

interface Base { f: String @secured(role: "BASE") }
interface Mid implements Base { f: String @secured(role: "MID") }
type T implements Mid & Base { f: String }
type Query { t: T }
'''
        def t = emitT(schema)

        expect:
        t.count('@get:Secured("MID")') == 1
        !t.contains('"BASE"')
    }

    def "a type listing a parent and its ancestor keeps an ancestor guard the parent does not redeclare, once"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION

interface Base { f: String @secured(role: "BASE") }
interface Mid implements Base { f: String }
type T implements Mid & Base { f: String }
type Query { t: T }
'''
        def t = emitT(schema)

        expect:
        t.count('@get:Secured("BASE")') == 1
        t.count('@get:Secured') == 1
    }

    def "nearest wins at every level of a chain whose types each list all their ancestors"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION

interface Base { f: String @secured(role: "BASE") }
interface Mid implements Base { f: String @secured(role: "MID") }
interface Top implements Mid & Base { f: String }
type T implements Top & Mid & Base { f: String }
type Query { t: T }
'''
        def t = emitT(schema)

        expect:
        t.count('@get:Secured("MID")') == 1
        t.count('@get:Secured') == 1
        !t.contains('"BASE"')
    }

    def "a guard only on the deepest ancestor reaches the type once through a chain"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION

interface Base { f: String @secured(role: "BASE") }
interface Mid implements Base { f: String }
interface Top implements Mid & Base { f: String }
type T implements Top & Mid & Base { f: String }
type Query { t: T }
'''
        def t = emitT(schema)

        expect:
        t.count('@get:Secured("BASE")') == 1
        t.count('@get:Secured') == 1
    }

    def "an unrelated sibling keeps its annotation next to a parent and its ancestor"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION
directive @audited on FIELD_DEFINITION

interface Base { f: String @secured(role: "BASE") }
interface Mid implements Base { f: String @secured(role: "MID") }
interface Other { f: String @audited }
type T implements Mid & Base & Other { f: String }
type Query { t: T }
'''
        def t = emitT(schema, [secured: 'com.example.Secured("{{role}}")', audited: 'com.example.Audited'])

        expect:
        t.count('@get:Secured("MID")') == 1
        t.count('@get:Audited') == 1
        !t.contains('"BASE"')
    }

    private String emitT(String schema, Map mapping = [secured: 'com.example.Secured("{{role}}")']) {
        def options = contractOptions().directiveAnnotations(mapping).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        assert !result.hasErrors()
        Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options).find { it.path() == 'com/example/model/T.kt' }.content()
    }

    @Unroll
    def "a mapped directive annotation of an interface field reaches the #style property of every implementer, at any depth"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION
directive @auditor on FIELD_DEFINITION

interface Base { secret: String @admin }
interface Mid implements Base { secret: String extra: String @auditor }
interface Other { note: String @auditor }
type Leaf implements Mid & Base & Other { secret: String extra: String note: String plain: String }
type Direct { secret: String @admin plain: String }
type Query { leaf: Leaf direct: Direct }
'''
        def options = contractOptions().modelStyle(style).directiveAnnotations([admin: 'com.example.Secured("ADMIN")', auditor: 'com.example.Secured("AUDITOR")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def leaf = files.find { it.path() == 'com/example/model/Leaf.kt' }.content()
        def direct = files.find { it.path() == 'com/example/model/Direct.kt' }.content()
        def mid = files.find { it.path() == 'com/example/model/Mid.kt' }.content()

        expect:
        !result.hasErrors()
        leaf =~ /(?s)@get:Secured\("ADMIN"\)\s+override (val|var) secret/
        leaf =~ /(?s)@get:Secured\("AUDITOR"\)\s+override (val|var) extra/
        leaf =~ /(?s)@get:Secured\("AUDITOR"\)\s+override (val|var) note/
        !(leaf =~ /Secured[^\n]*\s+(public )?(val|var) plain/)
        direct =~ /(?s)@get:Secured\("ADMIN"\)\s+(public )?(val|var) secret/
        !(direct =~ /(?s)Secured[^\n]*\s+(public )?(val|var) plain/)
        mid =~ /(?s)@get:Secured\("AUDITOR"\)\s+(public )?val extra/
        !(mid =~ /\bsecret\b/)
        !leaf.contains('@Secured')

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "a method-only annotation on an input field and on a union member field is a get: target, and the deprecated mapping stays on the parameter"() {
        given:
        def schema = '''directive @secured(role: String) on FIELD_DEFINITION | INPUT_FIELD_DEFINITION
directive @flag on FIELD_DEFINITION | INPUT_FIELD_DEFINITION

input Filter { secret: String @secured(role: "ADMIN") open: String old: String @deprecated(reason: "no") }
type Member { id: ID secret: String @secured(role: "ADMIN") }
union Pick = Member
type Query { probe(filter: Filter): String pick: Pick }
'''
        def options = contractOptions().directiveAnnotations([secured: 'com.example.Secured("{{role}}")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def input = files.find { it.path() == 'com/example/model/Filter.kt' }.content()
        def member = files.find { it.path() == 'com/example/model/Member.kt' }.content()

        expect:
        !result.hasErrors()
        input =~ /(?s)@get:Secured\("ADMIN"\)\s+(public )?val secret/
        !input.contains('@Secured')
        member =~ /(?s)@get:Secured\("ADMIN"\)\s+(public )?val secret/
        !member.contains('@Secured')
    }

    @Unroll
    def "a guard declared only on an intermediate interface is not repeated on it and still reaches the #style property of the implementer"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION

interface Base { f: String g: String }
interface Mid implements Base { f: String @admin g: String }
interface Top implements Mid & Base { f: String g: String }
type Leaf implements Top & Mid & Base { f: String g: String }
type Query { leaf: Leaf }
'''
        def options = contractOptions().modelStyle(style).directiveAnnotations([admin: 'com.example.Secured("ADMIN")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def leaf = files.find { it.path() == 'com/example/model/Leaf.kt' }.content()
        def mid = files.find { it.path() == 'com/example/model/Mid.kt' }.content()
        def top = files.find { it.path() == 'com/example/model/Top.kt' }.content()

        expect:
        !result.hasErrors()
        !(mid =~ /\b(f|g)\b/)
        !mid.contains('@get:Secured')
        !(top =~ /\b(f|g)\b/)
        leaf.count('@get:Secured("ADMIN")') == 1
        leaf =~ /(?s)@get:Secured\("ADMIN"\)\s+override (val|var) f/
        !(leaf =~ /(?s)Secured[^\n]*\s+override (val|var) g/)

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "a sealed interface does not repeat a guarded property and an object type written as an interface repeats it where no written interface carries it"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION
directive @open on OBJECT

interface Node { id: Int }
type Entity implements Node @open { id: Int @admin }
interface Staged { level: Int }
interface Phased implements Staged { level: Int @admin }
type Phase implements Phased & Staged { level: Int }
type Entity2 implements Phased & Staged @open { level: Int }
type Entity3 implements Staged @open { level: Int }
interface Guard { t: String @admin }
type Guarded implements Guard @open { t: String }
interface Same { f: Int @admin }
type Again implements Same @open { f: Int @admin }
type Query { entity: Entity entity2: Entity2 entity3: Entity3 phase: Phase guarded: Guarded again: Again }
'''
        def options = contractOptions().interfaceTypes(['@open']).directiveAnnotations([admin: 'com.example.Secured("ADMIN")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def source = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        !result.hasErrors()
        source('Entity') =~ /(?s)@get:Secured\("ADMIN"\)\s+override val id/
        source('Entity2') =~ /(?s)@get:Secured\("ADMIN"\)\s+override val level/
        !(source('Entity3') =~ /\blevel\b/)
        !(source('Phased') =~ /\blevel\b/)
        source('Staged') =~ /val level/
        source('Phase').count('@get:Secured("ADMIN")') == 1
        !(source('Guarded') =~ /\bt\b/)
        source('Guard') =~ /(?s)@get:Secured\("ADMIN"\)\s+(public )?val t/
        !(source('Again') =~ /\bf\b/)
        source('Same') =~ /(?s)@get:Secured\("ADMIN"\)\s+(public )?val f/
    }

    def "an interface that is not sealed keeps a guarded re-declaration unless the written interfaces above carry its annotations with the same value"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION
directive @root on FIELD_DEFINITION
directive @open on OBJECT

interface Staged { level: Int }
interface Phased implements Staged { level: Int @admin }
interface Deep implements Phased & Staged { level: Int }
interface Plain implements Phased & Staged { level: Int @admin }
type Phase implements Deep & Phased & Staged { level: Int }
interface Top { g: Int @admin }
interface Mid implements Top { g: Int @root }
type Open implements Mid & Top @open { g: Int @admin }
type Open2 implements Mid & Top @open { g: Int }
type Query { phase: Phase open: Open open2: Open2 }
'''
        def options = contractOptions().sealedAbstractTypes(SealedAbstractTypes.NEVER).interfaceTypes(['@open']).directiveAnnotations([admin: 'com.example.Secured("ADMIN")', root: 'com.example.Secured("ROOT")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def source = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        !result.hasErrors()
        source('Phased') =~ /(?s)@get:Secured\("ADMIN"\)\s+override val level/
        !(source('Deep') =~ /\blevel\b/)
        !(source('Plain') =~ /\blevel\b/)
        source('Phase').count('@get:Secured("ADMIN")') == 1
        source('Mid') =~ /(?s)@get:Secured\("ROOT"\)\s+override val g/
        source('Open') =~ /(?s)@get:Secured\("ADMIN"\)\s+override val g/
        source('Open2') =~ /(?s)@get:Secured\("ROOT"\)\s+override val g/
    }

    def "the values of a repeatable annotation are one unit for the rule that an interface does not repeat a property"() {
        given:
        def schema = '''directive @hdr(n: String!) repeatable on FIELD_DEFINITION
directive @open on OBJECT

interface A { x: Int @hdr(n: "1") @hdr(n: "2") }
interface Plain implements A { x: Int }
interface Same implements A { x: Int @hdr(n: "1") @hdr(n: "2") }
interface Fewer implements A { x: Int @hdr(n: "1") }
interface More implements A { x: Int @hdr(n: "1") @hdr(n: "2") @hdr(n: "3") }
interface Deep implements Plain & A { x: Int }
interface Part implements A { """doc""" x: Int @hdr(n: "2") }
interface Whole implements A & Part { x: Int @hdr(n: "1") @hdr(n: "2") }
type O implements A & Plain & Deep { x: Int }
type Query { o: O plain: Plain same: Same fewer: Fewer more: More deep: Deep whole: Whole }
'''
        def options = contractOptions().sealedAbstractTypes(SealedAbstractTypes.NEVER)
                .directiveAnnotations([hdr: 'com.example.Header(name = "X-{{n}}")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def source = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        !result.hasErrors()
        source('A').count('@get:Header') == 2
        !(source('Plain') =~ /\bx\b/)
        !(source('Same') =~ /\bx\b/)
        !(source('Deep') =~ /\bx\b/)
        source('Fewer').count('@get:Header') == 1
        source('Fewer') =~ /(?s)@get:Header\(name = "X-1"\)\s+override val x/
        source('More').count('@get:Header') == 3
        source('O').count('@get:Header') == 2
        source('Part').count('@get:Header') == 1
        source('Whole').count('@get:Header') == 2
        source('Whole') =~ /(?s)@get:Header\(name = "X-1"\).*override val x/
    }

    def "a sealed interface does not repeat a property whose annotation differs from the one above it"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION
directive @auditor on FIELD_DEFINITION

interface Gate { x: Int @admin }
interface GateMid implements Gate { x: Int @auditor }
type GateLeaf implements Gate & GateMid { x: Int }
type Query { leaf: GateLeaf }
'''
        def options = contractOptions().directiveAnnotations([admin: 'com.example.Secured("ADMIN")', auditor: 'com.example.Secured("AUDITOR")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def source = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        !result.hasErrors()
        source('Gate') =~ /sealed interface/
        !(source('GateMid') =~ /\bx\b/)
        source('GateLeaf').count('@get:Secured') == 1
        source('GateLeaf') =~ /(?s)@get:Secured\("AUDITOR"\)\s+override val x/
    }

    def "a model style of BEAN writes mutable classes with the properties of the interfaces overridden"() {
        given:
        def files = emit('kotlin-bean', options().toBuilder().modelStyle(ModelStyle.BEAN).build())

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "an input type with omission has an ArgumentValue for each nullable field"() {
        given:
        def files = emit('kotlin-input-omission', options().toBuilder().inputOmission(InputOmission.ARGUMENT_VALUE).build())

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "an object type that interfaceTypes selects is an interface, and NEVER writes plain interfaces"() {
        given:
        def files = emit('kotlin-interface-types', options().toBuilder().interfaceTypes(['Product']).sealedAbstractTypes(SealedAbstractTypes.NEVER).build())

        expect:
        files.find { it.path() == 'com/example/model/Product.kt' }.content().contains('public interface Product')
        !files.any { it.content().contains('sealed') }
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "the per-type root contracts and the per-field type contracts match the golden snapshot and compile"() {
        given:
        def files = emit('kotlin-per-type-contracts', options().toBuilder().rootContracts(RootContracts.PER_TYPE)
                .typeContracts(TypeContracts.PER_FIELD).build())

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    @Unroll
    def "the name constants of #constants match the golden snapshot and compile"() {
        given:
        def files = emit('kotlin-name-constants-' + constants.name().toLowerCase(), options().toBuilder().nameConstants(constants).build())

        expect:
        (constants == NameConstants.NONE) == files.findAll { it.path().contains('/names/') }.empty
        new KotlinInMemoryCompiler().assertCompiles(files)

        where:
        constants << [NameConstants.TYPES, NameConstants.NONE]
    }

    @Unroll
    def "the return options #name match the golden snapshot and compile"() {
        given:
        def files = emit('kotlin-return-options-' + name, options, CONTRACTS)

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)

        where:
        name                  | options
        'completion-stage'    | contractOptions().resolverReturnType('COMPLETION_STAGE').build()
        'class'               | contractOptions().resolverReturnType('java.util.concurrent.CompletableFuture').build()
        'async-fields'        | contractOptions().asyncResolverFields(['Query.book', '@slow', 'Book']).build()
        'environment'         | contractOptions().environmentParameter(true).build()
        'throws'              | contractOptions().throwsException(true).build()
        'optional'            | contractOptions().optionalForNullable(true).build()
        'data-fetcher-result' | contractOptions().dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews[]', 'Book.editors[]']).build()
        'suspend'             | contractOptions().kotlinSuspend(true).build()
        'flow'                | contractOptions().subscriptionReturnType('kotlinx.coroutines.flow.Flow').build()
        'suspend-flow'        | contractOptions().kotlinSuspend(true).subscriptionReturnType('kotlinx.coroutines.flow.Flow')
                .environmentParameter(true).throwsException(true).build()
        'combined'            | contractOptions().resolverReturnType('COMPLETION_STAGE').environmentParameter(true).throwsException(true)
                .optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews']).build()
    }

    def "the third-party compatibility preset writes beans and the asynchronous contracts"() {
        given:
        def files = emit('kotlin-compatibility', options().toBuilder().compatibility(Compatibility.THIRD_PARTY_CODEGEN).build())

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "mapped scalars are Kotlin types where the mapping names a java.lang class, and the mapped class otherwise"() {
        given:
        def files = emit('kotlin-type-mappings', contractOptions().typeMappings([Instant: 'java.time.Instant', Money: 'java.math.BigDecimal',
                Blob: 'java.lang.Object', Long: 'java.lang.Long']).build(), SCALARS)
        def account = files.find { it.path() == 'com/example/model/Account.kt' }.content()

        expect:
        account.contains('public val balance: Long')
        account.contains('public val opened: Instant?')
        account.contains('public val fee: BigDecimal?')
        account.contains('public val raw: Any?')
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "a mapped class with a lowercase simple name is a Kotlin type and compiles"() {
        given:
        def schema = 'scalar Date\ntype Pet { born: Date }\ntype Query { pet: Pet }\n'
        def options = Options.builder().packageName('com.example').language(Language.KOTLIN).typeMappings([Date: 'com.example.date']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('lower.graphqls', schema))
                .withOutputDirectory(dir.resolve('lower-out')).withOptions(options).build()
        def result = generator.generate()
        def files = result.files() + new GeneratedFile('com/example/date.kt', 'package com.example\n\nclass date\n')

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        files.find { it.path() == 'com/example/model/Pet.kt' }.content().contains('date?')
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "mapped Kotlin types implement equivalent and covariant interface properties"() {
        given:
        def schema = write('mapped-interface-wrapper.graphqls', '''
type Query { item: Item }
interface Node { value: Int! name: String }
type Item implements Node { value: Int! name: String! }
''')
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('mapped-interface-wrapper/out'))
                .withOptions(contractOptions().typeMappings(['Item.value': 'java.lang.Integer', 'Node.name': 'java.lang.CharSequence']).build())
                .build().generate()
        def files = result.files()
        def node = files.find { it.path() == 'com/example/model/Node.kt' }.content()
        def item = files.find { it.path() == 'com/example/model/Item.kt' }.content()

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        hasProperty(node, 'value', 'Int', false)
        hasProperty(node, 'name', 'CharSequence?', false)
        hasProperty(item, 'value', 'Int', true)
        hasProperty(item, 'name', 'String', true)
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "Kotlin type aliases can implement mapped interface properties in either direction"() {
        given:
        def schema = '''
type Query { item: Item }
interface Node { value: String items: [String!] }
type Item implements Node { value: String! items: [String!]! }
'''
        def schemaFile = write('kotlin-interface-alias.graphqls', schema)
        def alias = new GeneratedFile('example/Text.kt', 'package example\n\ntypealias Text = String\n')
        def parentMapped = GraphQLCodeGenerator.builder().withSchemaFiles(schemaFile).withOutputDirectory(dir.resolve('alias-parent/out'))
                .withOptions(contractOptions().typeMappings(['Node.value': 'example.Text', 'Node.items': 'example.Text']).build()).build().generate()
        def implementationMapped = GraphQLCodeGenerator.builder().withSchemaFiles(schemaFile)
                .withOutputDirectory(dir.resolve('alias-implementation/out'))
                .withOptions(contractOptions().typeMappings(['Item.value': 'example.Text', 'Item.items': 'example.Text']).build())
                .build().generate()

        expect:
        parentMapped.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        implementationMapped.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        new KotlinInMemoryCompiler().assertCompiles(parentMapped.files() + alias)
        new KotlinInMemoryCompiler().assertCompiles(implementationMapped.files() + alias)
    }

    def "the annotation options write Kotlin annotations: use-site targets, arrays, class literals and the deprecation message"() {
        given:
        def options = contractOptions()
                .directiveAnnotations([tagged: 'java.lang.SuppressWarnings({"{{label}}", "unchecked"})'])
                .modelAnnotations(['io.micronaut.core.annotation.TypeHint({java.lang.String.class, java.lang.Integer.class})'])
                .contractAnnotations(['io.micronaut.core.annotation.Internal']).build()
        def files = emit('kotlin-annotation-options', options, ANNOTATED)

        expect:
        files.find { it.path() == 'com/example/model/Item.kt' }.content().contains('@TypeHint(value = [String::class, Int::class])') ||
                files.find { it.path() == 'com/example/model/Item.kt' }.content().contains('@TypeHint(')
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "a bean with a mapped primitive, a field named other and a float compiles, and its equality reads the receiver"() {
        given:
        def schema = '''scalar Long

type Item {
  other: Item
  balance: Long!
  ratio: Float!
  count: Int!
}

type Query {
  item: Item
}
'''
        def files = emit('kotlin-bean-mapped-primitives', contractOptions().modelStyle(ModelStyle.BEAN).typeMappings([Long: 'java.lang.Long']).build(), schema)
        def item = files.find { it.path() == 'com/example/model/Item.kt' }.content()

        expect:
        item.contains('public var balance: Long = 0L')
        !item.contains('lateinit var balance')
        item.contains('Objects.equals(this.other, other.other)')
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "annotation values written for Java become Kotlin: arrays, class literals, nested annotations and dollar signs"() {
        expect:
        KotlinSyntax.annotationValue(java) == kotlin

        where:
        java                                                    | kotlin
        '{"a", "b"}'                                            | '["a", "b"]'
        '{java.lang.String.class}'                              | '[java.lang.String::class]'
        'com.example.Outer(@com.example.Inner("tag"))'          | 'com.example.Outer(com.example.Inner("tag"))'
        '"$label and ${service.name}"'                          | '"\\$label and \\${service.name}"'
        '"a@b.c {x} .class"'                                    | '"a@b.c {x} .class"'
        '{int.class, boolean.class, char.class}'                | '[Int::class, Boolean::class, Char::class]'
        '{String[].class, java.lang.String[][].class}'          | '[Array<String>::class, Array<Array<java.lang.String>>::class]'
        '{int[].class, long[][].class}'                         | '[IntArray::class, Array<LongArray>::class]'
        '{myint.class, a.int2.class}'                           | '[myint::class, a.int2::class]'
    }

    def "annotation options with primitive and array class literals compile with kotlinc"() {
        given:
        def options = contractOptions()
                .modelAnnotations(['io.micronaut.core.annotation.TypeHint({int.class, long.class, boolean.class, String[].class, int[].class, java.lang.String[][].class})'])
                .build()
        def files = emit('kotlin-annotation-class-literals', options, ANNOTATED)
        def item = files.find { it.path() == 'com/example/model/Item.kt' }.content()

        expect:
        item.contains('Array<String>::class')
        item.contains('IntArray::class')
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "kotlinc rejects a file that does not compile"() {
        expect:
        !new KotlinInMemoryCompiler().compile([new GeneratedFile('a/B.kt', 'package a\n\nclass B : Missing\n')]).empty
    }

    def "a client mode IR is not written by the Kotlin emitter"() {
        when:
        Emitters.forLanguage(Language.KOTLIN).emit(io.micronaut.graphql.tools.codegen.ir.Ir.EMPTY, contractOptions().mode(Mode.CLIENT).build())

        then:
        thrown(IllegalArgumentException)
    }

    private static Options.Builder contractOptions() {
        Options.builder().packageName('com.example').language(Language.KOTLIN)
    }

    private static Options options() {
        Options.builder().packageName('com.example').language(Language.KOTLIN)
                .resolverFields(['Product.summary']).build()
    }

    private List<GeneratedFile> emit(String caseName, Options options, String schema = SCHEMA) {
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        assert !result.hasErrors(): result.diagnostics().toString()
        def emitter = Emitters.forLanguage(Language.KOTLIN)
        assert emitter.language == Language.KOTLIN
        new GoldenFiles().assertEmits(caseName, emitter, result.ir(), options)
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }

    private static boolean hasProperty(String source, String name, String type, boolean overridden) {
        String identifier = "(?:${Pattern.quote(name)}|`\\Q${name}\\E`)"
        String propertyPattern = "(?m)^[\\h]*(?<modifiers>[^\\r\\n]*?\\b(?:val|var))[\\h]+(?<name>${identifier})" +
                '[\\h]*:[\\h]*(?<type>[^,\\h\\r\\n]+),?[\\h]*$'
        def matcher = Pattern.compile(propertyPattern).matcher(source)
        while (matcher.find()) {
            boolean isOverride = matcher.group('modifiers').split('[\\h]+').any { it == 'override' }
            if (matcher.group('name').replace('`', '') == name && matcher.group('type') == type && isOverride == overridden) {
                return true
            }
        }
        false
    }
}
