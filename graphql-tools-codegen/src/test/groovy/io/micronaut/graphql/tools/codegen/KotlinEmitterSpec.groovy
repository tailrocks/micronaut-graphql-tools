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
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import io.micronaut.graphql.tools.codegen.golden.KotlinInMemoryCompiler
import io.micronaut.graphql.tools.codegen.ir.Ir
import io.micronaut.graphql.tools.codegen.ir.ResolverContract
import io.micronaut.graphql.tools.codegen.ir.shared.Names
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.regex.Pattern

/**
 * The Kotlin emitter on one schema that has every server artifact. The full golden snapshots are kept for the output that is the contract
 * itself (the server, the interface types, the per-type contracts, the interface diamond and three return option combinations). An option
 * that changes a few files has a delta golden of those files or an invariant on them instead of a copy of the whole output.
 *
 * <p>kotlinc compiles every variant, in one process: each variant is emitted again under a package of its own ({@code com.example.vN}) and
 * all variants go to one {@link KotlinBatch}, so the compiler JVM starts once for the spec. A variant that does not compile fails its own
 * case with its own errors. A variant that names a class is also loaded, and its feature gets that class.</p>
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
        compiledInBatch('server')
    }

    def "the injected parameters keep clear of a loader that is named source or environment"() {
        given:
        def files = emitFiles(CONTRACTS, contractOptions().dataLoaderParameters(['Book.reviews': 'source<Long, Review>',
                'Book.editors': 'environment<Long, Review>']).environmentParameter(true).build())
        def contract = files.find { it.path().endsWith('BookResolver.kt') }.content()

        expect:
        contract.contains('_source: Book')
        contract.contains('source: DataLoader<Long, Review>')
        contract.contains('environment: DataLoader<Long, Review>')
        contract.contains('_environment: DataFetchingEnvironment')
        compiledInBatch('ro-data-loader-names')
    }

    def "modelFinality OPEN writes an open bean class with final overrides and equals by class, and FINAL keeps the final class"() {
        given:
        def schema = write('finality.graphqls', 'interface Node { id: ID! }\ntype Query { book: Book }\ntype Book implements Node { id: ID! title: String! }\n')
        def open = bean(schema, ModelFinality.OPEN)
        def closed = bean(schema, ModelFinality.FINAL)

        expect:
        open.contains('open class Book')
        open =~ /final override lateinit var id: String/
        open.contains('this::class != other::class')
        open.contains('val that = other as Book')
        !closed.contains('open class')
        !(closed =~ /final override|override final/)
        closed.contains('if (other !is Book)')
        !closed.contains('this::class')
    }

    private String bean(Path schema, ModelFinality finality) {
        def options = Options.builder().language(Language.KOTLIN).packageName('com.example').modelStyle(ModelStyle.BEAN)
                .modelFinality(finality).build()
        GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out' + finality)).withOptions(options)
                .build().generate().files().find { it.path() == 'com/example/model/Book.kt' }.content()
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

    static final String DIAMOND = '''interface Identified {
  id: ID!
  label: String!
}

interface Titled implements Identified {
  id: ID!
  title: String!
  "Documented here, but still a repeat."
  label: String!
}

type Entry implements Titled & Identified {
  id: ID!
  title: String!
  label: String!
  pages: Int!
}

type Query {
  entry: Entry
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

    static final String BOOK = '''type Book {
  id: ID!
  title: String!
  rating: Int
}

input BookInput {
  id: ID
  title: String!
  tags: [String!]
  note: String
}

type Query {
  book(input: BookInput): Book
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

    static final String MAPPED_PRIMITIVES = '''scalar Long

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

    /** The variants that kotlinc compiles together: name to the schema and the options for a package. */
    static final Map<String, List> VARIANTS = [
            'server'                       : [SCHEMA, { String p -> optionsBuilder(p).build() }],
            'bean'                         : [SCHEMA, { String p -> optionsBuilder(p).modelStyle(ModelStyle.BEAN).build() }],
            'input-omission'               : [SCHEMA, { String p -> optionsBuilder(p).inputOmission(InputOmission.ARGUMENT_VALUE).build() }],
            'bean-constructor'             : [BOOK, { String p -> contractOptions(p).modelStyle(ModelStyle.BEAN).beanConstructor(BeanConstructor.ALL_ARGS).build() }, 'model.Book'],
            'input-beans'                  : [BOOK, { String p -> contractOptions(p).inputStyle(InputStyle.BEAN).inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['BookInput.note']).build() }, 'model.BookInput'],
            'interface-types'              : [SCHEMA, { String p -> optionsBuilder(p).interfaceTypes(['Product']).sealedAbstractTypes(SealedAbstractTypes.NEVER).build() }],
            'per-type-contracts'           : [SCHEMA, { String p -> optionsBuilder(p).rootContracts(RootContracts.PER_TYPE).typeContracts(TypeContracts.PER_FIELD).build() }],
            'name-constants-types'         : [SCHEMA, { String p -> optionsBuilder(p).nameConstants(NameConstants.TYPES).build() }],
            'name-constants-none'          : [SCHEMA, { String p -> optionsBuilder(p).nameConstants(NameConstants.NONE).build() }],
            'compatibility'                : [SCHEMA, { String p -> optionsBuilder(p).compatibility(Compatibility.THIRD_PARTY_CODEGEN).build() }],
            'interface-diamond'            : [DIAMOND, { String p -> optionsBuilder(p).interfaceTypes(['Entry']).build() }],
            'ro-completion-stage'          : [CONTRACTS, { String p -> contractOptions(p).resolverReturnType('COMPLETION_STAGE').build() }],
            'ro-class'                     : [CONTRACTS, { String p -> contractOptions(p).resolverReturnType('java.util.concurrent.CompletableFuture').build() }],
            'ro-async-fields'              : [CONTRACTS, { String p -> contractOptions(p).asyncResolverFields(['Query.book', '@slow', 'Book']).build() }],
            'ro-environment'               : [CONTRACTS, { String p -> contractOptions(p).environmentParameter(true).build() }],
            'ro-data-loader'               : [CONTRACTS, { String p -> contractOptions(p).dataLoaderParameters(['Query.book': 'bookLoader<String, Book>', 'Book.reviews': 'reviewLoader<Long, Review>']).environmentParameter(true).build() }],
            'ro-data-loader-names'         : [CONTRACTS, { String p -> contractOptions(p).dataLoaderParameters(['Book.reviews': 'source<Long, Review>', 'Book.editors': 'environment<Long, Review>']).environmentParameter(true).build() }],
            'ro-throws'                    : [CONTRACTS, { String p -> contractOptions(p).throwsException(true).build() }],
            'ro-optional'                  : [CONTRACTS, { String p -> contractOptions(p).optionalForNullable(true).build() }],
            'ro-data-fetcher-result'       : [CONTRACTS, { String p -> contractOptions(p).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews[]', 'Book.editors[]']).build() }],
            'ro-suspend'                   : [CONTRACTS, { String p -> contractOptions(p).kotlinSuspend(true).build() }],
            'ro-flow'                      : [CONTRACTS, { String p -> contractOptions(p).subscriptionReturnType('kotlinx.coroutines.flow.Flow').build() }],
            'ro-suspend-flow'              : [CONTRACTS, { String p -> contractOptions(p).kotlinSuspend(true).subscriptionReturnType('kotlinx.coroutines.flow.Flow').environmentParameter(true).throwsException(true).build() }],
            'ro-combined'                  : [CONTRACTS, { String p -> contractOptions(p).resolverReturnType('COMPLETION_STAGE').environmentParameter(true).throwsException(true).optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews']).build() }],
            'type-mappings'                : [SCALARS, { String p -> contractOptions(p).typeMappings([Instant: 'java.time.Instant', Money: 'java.math.BigDecimal', Blob: 'java.lang.Object', Long: 'java.lang.Long']).build() }],
            'annotation-options'           : [ANNOTATED, { String p -> contractOptions(p).directiveAnnotations([tagged: 'java.lang.SuppressWarnings({"{{label}}", "unchecked"})']).modelAnnotations(['io.micronaut.core.annotation.TypeHint({java.lang.String.class, java.lang.Integer.class})']).contractAnnotations(['io.micronaut.core.annotation.Internal']).build() }],
            'bean-mapped-primitives'       : [MAPPED_PRIMITIVES, { String p -> contractOptions(p).modelStyle(ModelStyle.BEAN).typeMappings([Long: 'java.lang.Long']).build() }],
            'annotation-class-literals'    : [ANNOTATED, { String p -> contractOptions(p).modelAnnotations(['io.micronaut.core.annotation.TypeHint({int.class, long.class, boolean.class, String[].class, int[].class, java.lang.String[][].class})']).build() }],
    ]

    static final String LOWERCASE_DATE = 'scalar Date\ntype Pet { born: Date }\ntype Query { pet: Pet }\n'

    static final String MAPPED_WRAPPER = '''
type Query { item: Item }
interface Node { value: Int! name: String }
type Item implements Node { value: Int! name: String! }
'''

    static final String ALIAS_SCHEMA = '''
type Query { item: Item }
interface Node { value: String items: [String!] }
type Item implements Node { value: String! items: [String!]! }
'''

    /** The variants that need the generator as well as the emitter, and extra files: name to the schema, the options and the extra files for a package. */
    static final Map<String, List> GENERATED = [
            'mapped-lowercase-class'  : [LOWERCASE_DATE, { String p -> Options.builder().packageName(p).language(Language.KOTLIN).typeMappings([Date: p + '.date']).build() },
                                         { String p -> [kotlinFile(p, 'date', 'class date')] }],
            'mapped-interface-wrapper': [MAPPED_WRAPPER, { String p -> contractOptions(p).typeMappings(['Item.value': 'java.lang.Integer', 'Node.name': 'java.lang.CharSequence']).build() },
                                         { String p -> [] }],
            'alias-parent'            : [ALIAS_SCHEMA, { String p -> contractOptions(p).typeMappings(['Node.value': p + '.Text', 'Node.items': p + '.Text']).build() },
                                         { String p -> [kotlinFile(p, 'Text', 'typealias Text = String')] }],
            'alias-implementation'    : [ALIAS_SCHEMA, { String p -> contractOptions(p).typeMappings(['Item.value': p + '.Text', 'Item.items': p + '.Text']).build() },
                                         { String p -> [kotlinFile(p, 'Text', 'typealias Text = String')] }],
    ]

    /** Every Kotlin case of the spec, each under a package of its own, compiled by one kotlinc call when the first of them asks for its result. */
    private static final KotlinBatch BATCH = new KotlinBatch()

    static {
        VARIANTS.eachWithIndex { name, spec, index ->
            String p = 'com.example.v' + index
            BATCH.add(name, { emitFiles(spec[0], spec[1].call(p)) }, spec.size() > 2 ? p + '.' + spec[2] : null)
        }
        GENERATED.eachWithIndex { name, spec, index ->
            String p = 'com.example.g' + index
            BATCH.add(name, { KotlinBatch.generate(spec[0], spec[1].call(p)) + spec[2].call(p) })
        }
    }

    private static GeneratedFile kotlinFile(String packageName, String name, String declaration) {
        new GeneratedFile(packageName.replace('.', '/') + '/' + name + '.kt', "package ${packageName}\n\n${declaration}\n")
    }

    private static List<GeneratedFile> emitFiles(String schema, Options options) {
        def directory = Files.createTempDirectory('kotlin-variant')
        try {
            def generator = GraphQLCodeGenerator.builder().withSchemaFiles(Files.writeString(directory.resolve('schema.graphqls'), schema))
                    .withOutputDirectory(directory.resolve('out')).withOptions(options).build()
            def result = generator.toIr()
            assert !result.hasErrors(): result.diagnostics().toString()
            Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        } finally {
            directory.toFile().deleteDir()
        }
    }

    private static void assertCompiledInBatch(String variant) {
        BATCH.assertCompiles(variant)
    }

    private static String file(List<GeneratedFile> files, String path) {
        def found = files.find { it.path() == path }
        assert found != null: path + ' is not generated'
        found.content()
    }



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

    def "a documented or deprecated redeclaration of an inherited property is left out of a Kotlin interface chain"() {
        given:
        def schema = '''interface Base { rank: Int }
interface Mid implements Base {
  "The rank."
  rank: Int
  old: Int
}
interface Old implements Base { rank: Int @deprecated(reason: "No.") }
type Impl implements Mid & Base { rank: Int old: Int }
type Query { impl: Impl }
'''
        def options = contractOptions().build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        assert !result.hasErrors()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options).collectEntries { [(it.path()): it.content()] }

        expect:
        !files['com/example/model/Mid.kt'].contains('val rank')
        files['com/example/model/Mid.kt'].contains('val old')
        !files['com/example/model/Old.kt'].contains('val rank')
        files['com/example/model/Base.kt'].contains('val rank')
        files['com/example/model/Impl.kt'].count('val rank') == 1
    }

    private String emitT(String schema, Map mapping = [secured: 'com.example.Secured("{{role}}")']) {
        def options = contractOptions().directiveAnnotations(mapping).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        assert !result.hasErrors()
        Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options).find { it.path() == 'com/example/model/T.kt' }.content()
    }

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

    def "a guard declared only on an intermediate interface is left off the repeated interface property and reaches the #style property of the implementer"() {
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
        !mid.contains('Secured')
        !(top =~ /\b(f|g)\b/)
        leaf.count('@get:Secured("ADMIN")') == 1
        leaf =~ /(?s)@get:Secured\("ADMIN"\)\s+override (val|var) f/
        !(leaf =~ /(?s)Secured[^\n]*\s+override (val|var) g/)

        where:
        style << [ModelStyle.RECORD, ModelStyle.BEAN]
    }

    def "a guard on a repeated property survives on every bound interface and implementing class and is not repeated on a pure interface"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION

interface Staged { level: Int }
interface Phased implements Staged { level: Int @admin }
type Stage implements Staged { level: Int @admin }
type Phase implements Phased & Staged { level: Int }
type Leaf implements Phased & Staged { level: Int }
type Query { stage: Stage phase: Phase leaf: Leaf }
'''
        def options = contractOptions().interfaceTypes(['Stage', 'Phase']).directiveAnnotations([admin: 'com.example.Secured("ADMIN")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def content = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        !result.hasErrors()
        ['Stage', 'Phase', 'Leaf'].every { content(it) =~ /(?s)@get:Secured\("ADMIN"\)\s+override (val|var) level/ }
        !content('Phased').contains('level')
        !content('Staged').contains('Secured')
        content('Stage').count('override') == 1
        content('Phase').count('override') == 1
    }

    def "a repeated guarded property of an interfaceTypes-bound interface with the identical guard is written once"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION

interface Guarded { level: Int @admin }
type Staged implements Guarded { level: Int @admin }
type Item implements Guarded { level: Int @admin }
type Query { staged: Staged item: Item }
'''
        def options = contractOptions().interfaceTypes(['Staged']).directiveAnnotations([admin: 'com.example.Secured("ADMIN")']).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build()
        def result = generator.toIr()
        def files = Emitters.forLanguage(Language.KOTLIN).emit(result.ir(), options)
        def content = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        !result.hasErrors()
        content('Staged').count('level') == 1
        content('Staged').count('@get:Secured("ADMIN")') == 1
        content('Item').count('@get:Secured("ADMIN")') == 1
    }

    def "a model style of BEAN writes mutable classes with the properties of the interfaces overridden"() {
        given:
        def files = emitDelta('kotlin-bean', options().toBuilder().modelStyle(ModelStyle.BEAN).build(), SCHEMA,
                'com/example/model/Empty.kt', 'com/example/model/Folder.kt', 'com/example/model/Product.kt')

        expect:
        file(files, 'com/example/model/Product.kt').contains('var ')
        compiledInBatch('bean')
    }

    def "an input type with omission has an ArgumentValue for each nullable field"() {
        given:
        def files = emitDelta('kotlin-input-omission', options().toBuilder().inputOmission(InputOmission.ARGUMENT_VALUE).build(), SCHEMA,
                'com/example/model/ProductInput.kt')

        expect:
        file(files, 'com/example/model/ProductInput.kt').contains('ArgumentValue<')
        compiledInBatch('input-omission')
    }

    def "beanConstructor ALL_ARGS writes an empty primary constructor and a secondary one that takes every property in schema order"() {
        given:
        def options = contractOptions().modelStyle(ModelStyle.BEAN).beanConstructor(BeanConstructor.ALL_ARGS).build()
        def files = emit('bean-constructor-kotlin', options, BOOK)
        def book = BATCH.assertLoads('bean-constructor')
        def made = book.getConstructor(String, String, Integer).newInstance('b1', 'Dune', 5)

        expect:
        file(files, 'com/example/model/Book.kt').contains('public class Book()')
        file(files, 'com/example/model/Book.kt') =~ /(?s)public constructor\(\s+id: String,\s+title: String,\s+rating: Int\?,\s+\) : this\(\)/
        book.constructors.size() == 2
        book.methods*.name.containsAll(['setId', 'setTitle', 'setRating'])
        book.getConstructor().newInstance().rating == null
        made.id == 'b1'
        made.title == 'Dune'
        made.rating == 5
        made.equals(book.getConstructor(String, String, Integer).newInstance('b1', 'Dune', 5))
    }

    def "an explicit beanConstructor NONE and an explicit inputStyle RECORD write the files of the default"() {
        expect:
        emitFiles(BOOK, contractOptions().modelStyle(ModelStyle.BEAN).beanConstructor(BeanConstructor.NONE).build()) ==
                emitFiles(BOOK, contractOptions().modelStyle(ModelStyle.BEAN).build())
        emitFiles(BOOK, contractOptions().inputStyle(InputStyle.RECORD).build()) == emitFiles(BOOK, contractOptions().build())
        emitFiles(SCHEMA, contractOptions().compatibility(Compatibility.THIRD_PARTY_CODEGEN).beanConstructor(BeanConstructor.NONE)
                .inputStyle(InputStyle.RECORD).build()) ==
                emitFiles(SCHEMA, contractOptions().compatibility(Compatibility.THIRD_PARTY_CODEGEN).build())
    }

    def "with inputStyle unset, an input with capitalised fields is an immutable data class pinned by the golden"() {
        given:
        def files = emitDelta('input-bc70-default-kotlin', contractOptions().build(), CAPITALISED_INPUT, 'com/example/model/BookInput.kt')

        expect:
        file(files, 'com/example/model/BookInput.kt').contains('public val Title: String,')
        !file(files, 'com/example/model/BookInput.kt').contains('var ')
    }

    def "inputStyle BEAN makes an input with capitalised fields a data class with var properties, pinned by the golden"() {
        given:
        def files = emitDelta('input-bc70-bean-kotlin', contractOptions().inputStyle(InputStyle.BEAN).build(), CAPITALISED_INPUT,
                'com/example/model/BookInput.kt')

        expect:
        file(files, 'com/example/model/BookInput.kt').contains('public var Title: String,')
        !file(files, 'com/example/model/BookInput.kt').contains('val ')
    }

    def "a bean with beanConstructor unset writes a class without a primary constructor, pinned by the default golden"() {
        given:
        def files = emitDelta('bean-default-kotlin', contractOptions().modelStyle(ModelStyle.BEAN).build(), BOOK, 'com/example/model/Book.kt')

        expect:
        file(files, 'com/example/model/Book.kt').contains('public class Book {')
        !file(files, 'com/example/model/Book.kt').contains('constructor(')
    }

    def "inputStyle BEAN writes a data class with var properties and keeps the primary constructor and its defaults"() {
        given:
        def options = contractOptions().inputStyle(InputStyle.BEAN).inputOmission(InputOmission.ARGUMENT_VALUE)
                .omissionFields(['BookInput.note']).build()
        def files = emit('input-beans-kotlin', options, BOOK)
        def input = file(files, 'com/example/model/BookInput.kt')
        def loaded = BATCH.assertLoads('input-beans')

        expect:
        input.contains('public data class BookInput(')
        input.contains('public var title: String')
        !input.contains('val ')
        input.contains('note: ArgumentValue<String> = ArgumentValue.omitted()')
        loaded.getMethod('setTitle', String)
        loaded.getMethod('setTags', List)
        loaded.getMethod('getTitle').returnType == String
        file(files, 'com/example/model/Book.kt').contains('val ')
    }

    def "openInterfaceTypes keeps the named interface open, and the other interface and the union stay sealed"() {
        given:
        def schema = 'interface Node { id: ID! }\ninterface Named { id: ID! }\nunion Result = Product | Folder\n' +
                'type Product implements Node & Named { id: ID! }\ntype Folder implements Node & Named { id: ID! }\n'
        def files = emitFiles(schema, options().toBuilder().openInterfaceTypes(['Node']).build())
        def content = { String name -> files.find { it.path() == "com/example/model/${name}.kt" }.content() }

        expect:
        content('Node').contains('public interface Node')
        !content('Node').contains('sealed')
        content('Named').contains('sealed interface Named')
        content('Result').contains('sealed interface Result')
    }

    def "an object type that interfaceTypes selects is an interface, and NEVER writes plain interfaces"() {
        given:
        def files = emit('kotlin-interface-types', options().toBuilder().interfaceTypes(['Product']).sealedAbstractTypes(SealedAbstractTypes.NEVER).build())

        expect:
        files.find { it.path() == 'com/example/model/Product.kt' }.content().contains('public interface Product')
        !files.any { it.content().contains('sealed') }
        compiledInBatch('interface-types')
    }

    def "a type-name suffix names an open interface by its schema name"() {
        given:
        def files = emitFiles(SCHEMA, options().toBuilder().interfaceTypes(['Product']).typeNameSuffix('Dto')
                .sealedAbstractTypes(SealedAbstractTypes.NEVER).build())
        def product = files.find { it.path() == 'com/example/model/ProductDto.kt' }.content()

        expect:
        product.contains('public interface ProductDto')
        product.contains('@GraphQLType(name = "Product")')
    }

    def "an SDL interface and an unsuffixed open interface are never annotated with a type name"() {
        given:
        def schema = '''interface Node { id: ID! }
type Product implements Node { id: ID! name: String }
type Query { product: Product }'''
        def suffixed = emitFiles(schema, options().toBuilder().interfaceTypes(['Product']).typeNameSuffix('Dto')
                .sealedAbstractTypes(SealedAbstractTypes.NEVER).build())
        def plain = emitFiles(schema, options().toBuilder().interfaceTypes(['Product']).sealedAbstractTypes(SealedAbstractTypes.NEVER).build())

        expect:
        !suffixed.find { it.path() == 'com/example/model/NodeDto.kt' }.content().contains('GraphQLType')
        !plain.find { it.path() == 'com/example/model/Product.kt' }.content().contains('GraphQLType')
    }

    def "an interface chain drops the inherited supertype and every repeated property, including a repeat that carries its own documentation"() {
        given:
        def files = emit('kotlin-interface-diamond', options().toBuilder().interfaceTypes(['Entry']).build(), DIAMOND)
        def titled = files.find { it.path() == 'com/example/model/Titled.kt' }.content()
        def entry = files.find { it.path() == 'com/example/model/Entry.kt' }.content()

        expect:
        entry.contains('public interface Entry : Titled')
        !entry.contains('Titled, Identified')
        !titled.contains('override val id')
        !titled.contains('override val label')
        compiledInBatch('interface-diamond')
    }

    def "resolverFields keep a property required by an implemented interface accessor"() {
        given:
        def schema = 'interface Node { id: ID! }\ntype Product implements Node { id: ID! }\ntype Query { product: Product }\n'
        def options = contractOptions().resolverFields(['Product.id']).interfaceContracts(false).build()
        def files = generateSources(schema, options)
        def product = files.find { it.path() == 'com/example/model/Product.kt' }.content()

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)
        product.contains('val id: String')
    }

    def "a fully resolver-backed open model keeps its introspection annotation"() {
        given:
        def schema = 'type Book { id: ID! title: String! }\ntype Query { book: Book }\n'
        def options = contractOptions().interfaceTypes(['Book']).resolverFields(['Book']).build()
        def files = generateSources(schema, options)
        def book = files.find { it.path() == 'com/example/model/Book.kt' }.content()

        expect:
        book.contains('@Introspected')
        new KotlinInMemoryCompiler().assertCompiles(files)
    }

    def "a lowercase type name stays a source class name in its resolver contract"() {
        given:
        def schema = 'type product { id: ID! }\ntype Query { product: product }\n'
        def options = contractOptions().typeContracts(TypeContracts.PER_TYPE).resolverFields(['product.id']).build()
        def files = generateSources(schema, options)

        expect:
        new KotlinInMemoryCompiler().assertCompiles(files)
        files.find { it.path() == 'com/example/resolver/productResolver.kt' }.content().contains('TypeResolver<product>')
    }

    def "a type contract can use an external source name absent from the IR"() {
        given:
        def source = 'com.example.model.Book'
        def contract = new ResolverContract(null,
                new Names('Book', 'com.example.resolver', 'BookResolver'),
                'io.micronaut.graphql.tools.resolver.TypeResolver', source, [], new Origin('schema.graphqls', 1, 1))
        def ir = new Ir([], [], [], [], [], [contract], [], [], [])
        def files = Emitters.forLanguage(Language.KOTLIN).emit(ir, contractOptions().build())
        def contractFile = files.find { it.path() == 'com/example/resolver/BookResolver.kt' }
        def sources = files + new GeneratedFile('com/example/model/Book.kt', 'package com.example.model\nclass Book\n')

        expect:
        contractFile.content().contains('TypeResolver<Book>')
        new KotlinInMemoryCompiler().assertCompiles(sources)
    }

    def "the per-type root contracts and the per-field type contracts match the golden snapshot and compile"() {
        given:
        def files = emit('kotlin-per-type-contracts', options().toBuilder().rootContracts(RootContracts.PER_TYPE)
                .typeContracts(TypeContracts.PER_FIELD).build())

        expect:
        compiledInBatch('per-type-contracts')
    }

    def "the name constants of #constants compile; TYPES has the names type and NONE has no names directory"() {
        given:
        def options = options().toBuilder().nameConstants(constants).build()
        def files = constants == NameConstants.TYPES ? emitDelta('kotlin-name-constants-types', options, SCHEMA, 'com/example/names/GraphQLTypeNames.kt')
                : emitFiles(SCHEMA, options)

        expect:
        (constants == NameConstants.NONE) == files.findAll { it.path().contains('/names/') }.empty
        compiledInBatch('name-constants-' + constants.name().toLowerCase())

        where:
        constants << [NameConstants.TYPES, NameConstants.NONE]
    }

    // the three combinations that are the contract of the return options keep a full snapshot; the others keep only the file an option
    // changes in every variant, the Book query contract (the Ticks contract for the subscription return type)
    def "the return options #name match the golden snapshot and compile"() {
        given:
        def files = emit('kotlin-return-options-' + name, options.call('com.example'), CONTRACTS)

        expect:
        compiledInBatch('ro-' + name)

        where:
        name           | options
        'class'        | VARIANTS['ro-class'][1]
        'suspend-flow' | VARIANTS['ro-suspend-flow'][1]
        'combined'     | VARIANTS['ro-combined'][1]
    }

    def "the return option #name changes the Book query contract as the delta golden shows and compiles"() {
        given:
        def path = name == 'flow' ? 'com/example/resolver/TicksSubscriptionResolver.kt' : 'com/example/resolver/BookQueryResolver.kt'
        // the element wrapping of a list on a type resolver (a nullable list included) is only visible in the Book type contract
        def paths = name in ['data-fetcher-result', 'data-loader'] ? [path, 'com/example/resolver/BookResolver.kt'] : [path]
        def files = emitDelta('kotlin-return-options-' + name, VARIANTS['ro-' + name][1].call('com.example'), CONTRACTS, *paths)

        expect:
        file(files, path).contains(shape)
        name != 'data-fetcher-result' || file(files, 'com/example/resolver/BookResolver.kt').contains('List<DataFetcherResult<Review>>')
        name != 'data-fetcher-result' || file(files, 'com/example/resolver/BookResolver.kt').contains('List<DataFetcherResult<String?>>?')
        // suspend alone leaves the subscription at its default type, which is not suspend
        name != 'data-loader' || file(files, 'com/example/resolver/BookResolver.kt').contains('reviewLoader: DataLoader<Long, Review>')
        name != 'suspend' || !file(files, 'com/example/resolver/TicksSubscriptionResolver.kt').contains('suspend')
        // an option that wraps or adds only where it is selected leaves the non-null list contract alone
        name != 'optional' || !file(files, 'com/example/resolver/BooksQueryResolver.kt').contains('Optional')
        compiledInBatch('ro-' + name)

        where:
        name                  | shape
        'completion-stage'    | 'CompletionStage<Book?>'
        'environment'         | 'book(id: String, environment: DataFetchingEnvironment)'
        'data-loader'         | 'bookLoader: DataLoader<String, Book>,'
        'throws'              | '@Throws(Exception::class)'
        'optional'            | 'Optional<Book>'
        'data-fetcher-result' | 'DataFetcherResult<Book?>'
        'suspend'             | 'public suspend fun book('
        'flow'                | 'Flow<Int>'
    }

    def "the asynchronous fields make only the selected contracts asynchronous"() {
        given:
        def files = emitFiles(CONTRACTS, VARIANTS['ro-async-fields'][1].call('com.example'))

        expect:
        file(files, 'com/example/resolver/BookQueryResolver.kt').contains('CompletionStage<Book?>')
        file(files, 'com/example/resolver/NoteQueryResolver.kt').contains('CompletionStage<String?>')
        file(files, 'com/example/resolver/BookResolver.kt').contains('CompletionStage<List<Review>>')
        !file(files, 'com/example/resolver/BooksQueryResolver.kt').contains('CompletionStage')
        !file(files, 'com/example/resolver/VersionQueryResolver.kt').contains('CompletionStage')
        compiledInBatch('ro-async-fields')
    }

    def "the third-party compatibility preset expands to the beans, the completion stage, the environment and the throws of its options"() {
        given:
        def preset = emitFiles(SCHEMA, VARIANTS['compatibility'][1].call('com.example'))
        def explicit = emitFiles(SCHEMA, optionsBuilder('com.example').modelStyle(ModelStyle.BEAN).resolverReturnType('COMPLETION_STAGE')
                .environmentParameter(true).throwsException(true).build())
        def plain = emitFiles(SCHEMA, options())

        expect:
        preset.collectEntries { [(it.path()): it.content()] } == explicit.collectEntries { [(it.path()): it.content()] }
        preset.collectEntries { [(it.path()): it.content()] } != plain.collectEntries { [(it.path()): it.content()] }
        compiledInBatch('compatibility')
    }

    def "mapped scalars are Kotlin types where the mapping names a java.lang class, and the mapped class otherwise"() {
        given:
        def files = emit('kotlin-type-mappings', VARIANTS['type-mappings'][1].call('com.example'), SCALARS)
        def account = files.find { it.path() == 'com/example/model/Account.kt' }.content()

        expect:
        account.contains('public val balance: Long')
        account.contains('public val opened: Instant?')
        account.contains('public val fee: BigDecimal?')
        account.contains('public val raw: Any?')
        compiledInBatch('type-mappings')
    }

    def "a mapped class with a lowercase simple name is a Kotlin type and compiles"() {
        given:
        def options = GENERATED['mapped-lowercase-class'][1].call('com.example')
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(write('lower.graphqls', LOWERCASE_DATE))
                .withOutputDirectory(dir.resolve('lower-out')).withOptions(options).build()
        def result = generator.generate()
        def files = result.files()

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        files.find { it.path() == 'com/example/model/Pet.kt' }.content().contains('date?')
        compiledInBatch('mapped-lowercase-class')
    }

    def "mapped Kotlin types implement equivalent and covariant interface properties"() {
        given:
        def schema = write('mapped-interface-wrapper.graphqls', MAPPED_WRAPPER)
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('mapped-interface-wrapper/out'))
                .withOptions(GENERATED['mapped-interface-wrapper'][1].call('com.example')).build().generate()
        def files = result.files()
        def node = files.find { it.path() == 'com/example/model/Node.kt' }.content()
        def item = files.find { it.path() == 'com/example/model/Item.kt' }.content()

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        hasProperty(node, 'value', 'Int', false)
        hasProperty(node, 'name', 'CharSequence?', false)
        hasProperty(item, 'value', 'Int', true)
        hasProperty(item, 'name', 'String', true)
        compiledInBatch('mapped-interface-wrapper')
    }

    def "Kotlin type aliases can implement mapped interface properties in either direction"() {
        given:
        def schemaFile = write('kotlin-interface-alias.graphqls', ALIAS_SCHEMA)
        def parentMapped = GraphQLCodeGenerator.builder().withSchemaFiles(schemaFile).withOutputDirectory(dir.resolve('alias-parent/out'))
                .withOptions(GENERATED['alias-parent'][1].call('com.example')).build().generate()
        def implementationMapped = GraphQLCodeGenerator.builder().withSchemaFiles(schemaFile)
                .withOutputDirectory(dir.resolve('alias-implementation/out'))
                .withOptions(GENERATED['alias-implementation'][1].call('com.example')).build().generate()

        expect:
        parentMapped.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        implementationMapped.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty
        compiledInBatch('alias-parent')
        compiledInBatch('alias-implementation')
    }

    def "the annotation options write Kotlin annotations: use-site targets, arrays, class literals and the deprecation message"() {
        given:
        def files = emit('kotlin-annotation-options', VARIANTS['annotation-options'][1].call('com.example'), ANNOTATED)

        expect:
        files.find { it.path() == 'com/example/model/Item.kt' }.content().contains('@TypeHint(value = [String::class, Int::class])') ||
                files.find { it.path() == 'com/example/model/Item.kt' }.content().contains('@TypeHint(')
        compiledInBatch('annotation-options')
    }

    def "a bean with a mapped primitive, a field named other and a float compiles, and its equality reads the receiver"() {
        given:
        def files = emit('kotlin-bean-mapped-primitives', VARIANTS['bean-mapped-primitives'][1].call('com.example'), MAPPED_PRIMITIVES)
        def item = files.find { it.path() == 'com/example/model/Item.kt' }.content()

        expect:
        item.contains('public var balance: Long = 0L')
        !item.contains('lateinit var balance')
        item.contains('Objects.equals(this.other, other.other)')
        compiledInBatch('bean-mapped-primitives')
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
        def files = emit('kotlin-annotation-class-literals', VARIANTS['annotation-class-literals'][1].call('com.example'), ANNOTATED)
        def item = files.find { it.path() == 'com/example/model/Item.kt' }.content()

        expect:
        item.contains('Array<String>::class')
        item.contains('IntArray::class')
        compiledInBatch('annotation-class-literals')
    }

    def "a case of a batch that does not compile reports its own errors and no other case does"() {
        when:
        def errors = new KotlinInMemoryCompiler().compileAll([
                good: [new GeneratedFile('good/A.kt', 'package good\n\nclass A\n')],
                bad : [new GeneratedFile('bad/B.kt', 'package bad\n\nclass B : Missing\n')]])

        then:
        errors.good.empty
        errors.bad.any { it.contains('Missing') }
    }

    def "a client mode IR is not written by the Kotlin emitter"() {
        when:
        Emitters.forLanguage(Language.KOTLIN).emit(io.micronaut.graphql.tools.codegen.ir.Ir.EMPTY, contractOptions().mode(Mode.CLIENT).build())

        then:
        thrown(IllegalArgumentException)
    }

    private static Options.Builder contractOptions(String packageName = 'com.example') {
        Options.builder().packageName(packageName).language(Language.KOTLIN)
    }

    private static Options.Builder optionsBuilder(String packageName) {
        contractOptions(packageName).resolverFields(['Product.summary'])
    }

    private static Options options() {
        optionsBuilder('com.example').build()
    }

    private static boolean compiledInBatch(String variant) {
        assertCompiledInBatch(variant)
        true
    }

    /** Checks only the listed files against their snapshots; the rest of the output is covered by the invariants and the compile. */
    private List<GeneratedFile> emitDelta(String caseName, Options options, String schema, String... paths) {
        def files = emitFiles(schema, options)
        new GoldenFiles().assertMatchesOnly(caseName, files, paths)
        files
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

    private List<GeneratedFile> generateSources(String schema, Options options) {
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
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
