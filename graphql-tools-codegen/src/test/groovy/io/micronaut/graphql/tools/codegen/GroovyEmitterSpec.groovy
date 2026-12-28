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
import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.lang.reflect.Modifier

import java.nio.file.Files
import java.nio.file.Path

class GroovyEmitterSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''directive @open on OBJECT

directive @slow on FIELD_DEFINITION

scalar Instant

"A book."
type Book implements Node {
  id: ID!
  "The title."
  title: String!
  subtitle: String
  tags: [String!]!
  notes: [String]
  added: Instant
  genre: Genre!
  year: Int!
  rating: Float
  available: Boolean!
  oldTitle: String @deprecated(reason: "Use title.")
  "Computed by a type contract."
  summary: String!
  reviews(first: Int): [Review!]!
  related(first: Int): [Book]  @slow
}

type Review implements Node {
  id: ID!
  stars: Int!
}

"A note is a hand-written class: the generator writes an interface for it."
type Note implements Node @open {
  id: ID!
  text: String!
}

type Author {
  name: String!
}

interface Node {
  id: ID!
}

enum Genre {
  "Made up."
  FICTION
  SCIENCE
}

union SearchResult = Book | Author

input BookFilter {
  title: String
  genre: Genre
  minYear: Int
  tags: [String!]
}

input BookInput {
  title: String!
  genre: Genre!
}

type Query {
  book(id: ID!): Book
  books(filter: BookFilter): [Book!]!
  node(id: ID!): Node
  search(text: String!): [SearchResult!]!
}

type Mutation {
  addBook(input: BookInput!): Book!
}

type Subscription {
  bookAdded: Book!
}
'''

    def "the server output of every artifact kind matches the golden snapshot and compiles with groovyc"() {
        given:
        def files = generate(SCHEMA, base().resolverFields(['Book.summary', 'Book.reviews']).inputOmission(InputOmission.ARGUMENT_VALUE)
                .interfaceTypes(['@open']).typeMappings([Instant: 'java.time.Instant']).build())

        expect:
        new GoldenFiles().assertMatches('groovy-server', files)
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "the BEAN style writes mutable properties and compiles"() {
        given:
        def files = generate(SCHEMA, base().modelStyle(ModelStyle.BEAN).inputOmission(InputOmission.ARGUMENT_VALUE)
                .typeMappings([Instant: 'java.time.Instant']).build())

        expect:
        new GoldenFiles().assertMatches('groovy-bean', files.findAll { it.path().contains('/model/') })
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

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

    def "beanConstructor ALL_ARGS changes nothing in Groovy, which already has the positional constructor"() {
        given:
        def today = generate(BOOK, base().modelStyle(ModelStyle.BEAN).build())
        def files = generate(BOOK, base().modelStyle(ModelStyle.BEAN).beanConstructor(BeanConstructor.ALL_ARGS).build())

        expect:
        files == today
        new GoldenFiles().assertMatches('bean-constructor-groovy', files)
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "beanConstructor ALL_ARGS gives the Groovy bean the positional constructor in schema order and a setter for each property"() {
        given:
        def book = new GroovyInMemoryCompiler().load(generate(BOOK, base().modelStyle(ModelStyle.BEAN).beanConstructor(BeanConstructor.ALL_ARGS).build()))
                .loadClass('com.example.model.Book')
        def made = book.getConstructor(String, String, Integer).newInstance('b1', 'Dune', 5)

        expect:
        made.getId() == 'b1'
        made.getTitle() == 'Dune'
        made.getRating() == 5
        book.getMethod('setId', String)
        book.getMethod('setTitle', String)
        book.getMethod('setRating', Integer)
    }

    def "a Groovy bean with beanConstructor unset matches the default golden"() {
        given:
        def files = generate(BOOK, base().modelStyle(ModelStyle.BEAN).build())

        expect:
        new GoldenFiles().assertMatchesOnly('bean-default-groovy', files, 'com/example/model/Book.groovy')
    }

    def "inputStyle changes nothing in Groovy for capitalised input fields, which match one golden in both styles"() {
        given:
        def today = generate(CAPITALISED_INPUT, base().build())
        def files = generate(CAPITALISED_INPUT, base().inputStyle(InputStyle.BEAN).build())

        expect:
        files == today
        new GoldenFiles().assertMatchesOnly('input-bc70-groovy', today, 'com/example/model/BookInput.groovy')
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "inputStyle BEAN changes nothing in Groovy, whose inputs are mutable classes in every style"() {
        given:
        def options = { InputStyle style -> base().inputStyle(style).inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['BookInput.note']).build() }
        def today = generate(BOOK, options(InputStyle.RECORD))
        def files = generate(BOOK, options(InputStyle.BEAN))

        expect:
        files == today
        new GoldenFiles().assertMatches('input-beans-groovy', files)
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "the contract options compile with groovyc and match the golden snapshot"() {
        given:
        def files = generate(SCHEMA, base().resolverReturnType('COMPLETION_STAGE').environmentParameter(true).throwsException(true)
                .optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews'])
                .resolverFields(['Book.summary', 'Book.reviews', 'Book.related'])
                .typeMappings([Instant: 'java.time.Instant']).build())

        expect:
        new GoldenFiles().assertMatches('groovy-contracts', files.findAll { it.path().contains('/resolver/') })
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "a DataLoader parameter compiles with groovyc and matches the golden snapshot"() {
        given:
        def files = generate(SCHEMA, base().dataLoaderParameters(['Query.book': 'bookLoader<String, Book>', 'Book.reviews': 'reviewLoader<Long, Review>'])
                .resolverFields(['Book.reviews']).environmentParameter(true).typeMappings([Instant: 'java.time.Instant']).build())

        expect:
        new GoldenFiles().assertMatches('groovy-data-loader', files.findAll { it.path().contains('/resolver/') })
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "resolverFields keep a property required by an implemented interface accessor"() {
        given:
        def schema = 'interface Node { id: ID! }\ntype Product implements Node { id: ID! }\ntype Query { product: Product }\n'
        def options = base().resolverFields(['Product.id']).interfaceContracts(false).build()
        def files = generate(schema, options)
        def product = files.find { it.path() == 'com/example/model/Product.groovy' }.content()

        expect:
        new GroovyInMemoryCompiler().assertCompiles(files)
        product.contains(' id')
    }

    def "a fully resolver-backed open model keeps its introspection annotation"() {
        given:
        def schema = 'type Book { id: ID! title: String! }\ntype Query { book: Book }\n'
        def files = generate(schema, base().interfaceTypes(['Book']).resolverFields(['Book']).build())
        def book = files.find { it.path() == 'com/example/model/Book.groovy' }.content()

        expect:
        book.contains('@Introspected')
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "the options #name produce sources that groovyc compiles"() {
        expect:
        new GroovyInMemoryCompiler().assertCompiles(generate(SCHEMA, options.typeMappings([Instant: 'java.time.Instant']).build()))

        where:
        name                        | options
        'default'                   | base()
        'prefix and suffix'         | base().typeNamePrefix('Gql').typeNameSuffix('Dto')
        'no nullable annotation'    | base().nullableAnnotation('')
        'JSpecify nullable'         | base().nullableAnnotation('org.jspecify.annotations.Nullable')
        'no generated annotation'   | base().generatedAnnotation('')
        'never sealed'              | base().sealedAbstractTypes(SealedAbstractTypes.NEVER)
        'interfaces of the types'   | base().interfaceTypes(['Book', 'Review'])
        'contracts per type'        | base().rootContracts(RootContracts.PER_TYPE).typeContracts(TypeContracts.PER_TYPE)
        'no contracts'              | base().rootContracts(RootContracts.NONE).typeContracts(TypeContracts.NONE)
        'name constants of types'   | base().nameConstants(NameConstants.TYPES)
        'no name constants'         | base().nameConstants(NameConstants.NONE)
        'a plain class return'      | base().resolverReturnType('reactor.core.publisher.Mono').subscriptionReturnType('reactor.core.publisher.Flux')
        'third-party compatibility' | base().compatibility(Compatibility.THIRD_PARTY_CODEGEN)
        'omission of chosen fields' | base().inputOmission(InputOmission.ARGUMENT_VALUE).omissionFields(['BookFilter.title'])
        'separate packages'         | base().modelPackage('com.example.m').resolverPackage('com.example.r').namesPackage('com.example.n')
    }

    def "a model is a final class with read-only properties in the order of the fields, and the introspection reads it by getters"() {
        given:
        def loader = load()
        def book = loader.loadClass('com.example.model.Book')

        expect:
        book.isAnnotationPresent(Introspected)
        !book.isRecord()
        Modifier.isFinal(book.modifiers)
        book.declaredFields.findAll { !it.synthetic }*.name == ['id', 'title', 'subtitle', 'tags', 'notes', 'added', 'genre', 'year',
                                                              'rating', 'available', 'oldTitle']
        book.declaredFields.findAll { !it.synthetic }.every { Modifier.isFinal(it.modifiers) && Modifier.isPrivate(it.modifiers) }
        book.getMethod('getTitle').returnType == String
        book.getMethod('getYear').returnType == int
        book.methods.findAll { it.name.startsWith('set') && it.name != 'setMetaClass' && it.declaringClass == book }.isEmpty()
        (book.interfaces*.simpleName as Set) - 'GroovyObject' == ['Node', 'SearchResult'] as Set
        book.getMethod('getSubtitle').annotatedReturnType.isAnnotationPresent(io.micronaut.core.annotation.Nullable) ||
                book.getDeclaredField('subtitle').isAnnotationPresent(io.micronaut.core.annotation.Nullable)
    }

    def "a model can be built positionally and compared, and has a text form"() {
        given:
        def loader = load()
        def pet = loader.loadClass('com.example.model.Author').getConstructor(String).newInstance('Ada')

        expect:
        pet == loader.loadClass('com.example.model.Author').getConstructor(String).newInstance('Ada')
        pet.hashCode() == loader.loadClass('com.example.model.Author').getConstructor(String).newInstance('Ada').hashCode()
        pet.toString() == 'com.example.model.Author(Ada)'
    }

    def "an input is a class with writable properties and a constructor without arguments that the introspection uses"() {
        given:
        def filter = load().loadClass('com.example.model.BookFilter')

        expect:
        filter.isAnnotationPresent(Introspected)
        filter.getConstructor().newInstance() != null
        filter.getMethod('setTitle', io.micronaut.graphql.tools.input.ArgumentValue)
        filter.getMethod('getMinYear').genericReturnType.typeName == 'io.micronaut.graphql.tools.input.ArgumentValue<java.lang.Integer>'
    }

    def "a union and an interface are sealed with their members, and a selected object type is a non-sealed member"() {
        given:
        def loader = load()
        def permits = { String name -> loader.loadClass('com.example.model.' + name).permittedSubclasses*.simpleName }

        expect:
        loader.loadClass('com.example.model.SearchResult').isSealed()
        permits('SearchResult') == ['Book', 'Author']
        permits('Node') == ['Book', 'Review', 'Note']
        loader.loadClass('com.example.model.Note').isInterface()
        !loader.loadClass('com.example.model.Note').isSealed()
        generate(SCHEMA, base().interfaceTypes(['@open']).build()).find { it.path() == 'com/example/model/Note.groovy' }.content()
                .contains('public non-sealed interface Note extends Node')
    }

    def "openInterfaceTypes keeps the named interface open and the other sealed types sealed"() {
        given:
        def files = generate(SCHEMA, base().openInterfaceTypes(['Node']).build())
        def content = { String name -> files.find { it.path() == "com/example/model/${name}.groovy" }.content() }

        expect:
        !content('Node').contains('sealed')
        content('SearchResult').contains('sealed interface SearchResult')
    }

    def "an interface declares getters, so that a Groovy property implements it"() {
        given:
        def node = load().loadClass('com.example.model.Node')

        expect:
        node.declaredMethods*.name == ['getId']
        Modifier.isAbstract(node.getMethod('getId').modifiers)
    }

    def "a description is Javadoc of the property, and a deprecation is the annotation and the tag"() {
        when:
        def book = generate(SCHEMA).find { it.path() == 'com/example/model/Book.groovy' }.content()

        then:
        book.contains('/**\n * A book.\n */')
        book.contains('    /**\n     * The title.\n     */\n    final String title;')
        book.contains('    /**\n     * @deprecated Use title.\n     */\n    @Deprecated\n    final @Nullable String oldTitle;')
    }

    def "a guarded field #field is the property #property with a rename when its getter names another, and is never left as an unguarded twin"() {
        given:
        def schema = "directive @admin on FIELD_DEFINITION\ntype Pet { $field: String @admin }\ntype Query { pet: Pet }\n"
        def files = generate(schema, base().directiveAnnotations([admin: 'javax.annotation.processing.SupportedOptions("ADMIN")']).build())
        def pet = files.find { it.path() == 'com/example/model/Pet.groovy' }.content()

        expect:
        pet.contains("final @Nullable String $property;")
        pet.contains("get$accessor()")
        pet.contains('@GraphQLField("' + field + '")') == renamed
        !renamed || !pet.contains("String $field;")

        where:
        field   | property | accessor | renamed
        'token' | 'token'  | 'Token'  | false
        'xAxis' | 'xAxis'  | 'XAxis'  | false
        'URL'   | 'URL'    | 'URL'    | false
        'isFoo' | 'isFoo'  | 'IsFoo'  | false
        'Upper' | 'upper'  | 'Upper'  | true
        'X'     | 'x'      | 'X'      | true
        'aB'    | 'AB'     | 'AB'     | true
        'xURL'  | 'XURL'   | 'XURL'   | true
        'AB1'   | 'aB1'    | 'AB1'    | true
    }

    def "with the default options a guarded input field keeps its name, and a guarded model property takes its getter's name"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION | INPUT_FIELD_DEFINITION
input BookInput { Title: String @admin aB: String }
type Pet { AB1: String @admin id: ID }
type Query { pet(input: BookInput): Pet }
'''
        def files = generate(schema, base().directiveAnnotations([admin: 'groovy.transform.Memoized']).build())
        def input = files.find { it.path() == 'com/example/model/BookInput.groovy' }.content()
        def pet = files.find { it.path() == 'com/example/model/Pet.groovy' }.content()

        expect:
        input.contains('    @Nullable String Title;')
        !input.contains('String title;')
        input =~ /(?s)@Memoized\s+public [^\n]*getTitle\(\)/
        pet.contains('final @Nullable String aB1;')
        pet.contains('@GraphQLField("AB1")')
        !pet.contains('String AB1;')
        pet =~ /(?s)@Memoized\s+public [^\n]*getAB1\(\)/
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "a method-only annotation on an input field and on a union member field is on an explicit getter, never on the final field"() {
        given:
        def schema = '''directive @admin on FIELD_DEFINITION | INPUT_FIELD_DEFINITION
input Filter { secret: String @admin open: String }
type Member { id: ID secret: String @admin }
union Pick = Member
type Query { probe(filter: Filter): String pick: Pick }
'''
        def files = generate(schema, base().directiveAnnotations([admin: 'groovy.transform.Memoized']).build())
        def input = files.find { it.path() == 'com/example/model/Filter.groovy' }.content()
        def member = files.find { it.path() == 'com/example/model/Member.groovy' }.content()

        expect:
        input =~ /(?s)@Memoized\s+public [^\n]*getSecret\(\)/
        member =~ /(?s)@Memoized\s+public [^\n]*getSecret\(\)/
        !input.contains('@Memoized\n    final')
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "a dollar sign in an annotation text is escaped and a Java array initializer is a Groovy list"() {
        given:
        def schema = 'directive @doc(text: String!) on OBJECT\ntype Pet @doc(text: "costs $5 or ${x}") { id: ID! }\n'
        def files = generate(schema, base().directiveAnnotations([doc: 'javax.annotation.processing.SupportedOptions({"{{text}}", "b"})'])
                .modelAnnotations(['javax.annotation.processing.SupportedAnnotationTypes({"a$b", "c"})']).build())
        def pet = files.find { it.path() == 'com/example/model/Pet.groovy' }.content()

        expect:
        pet.contains('@SupportedAnnotationTypes(["a\\$b", "c"])')
        pet.contains('@SupportedOptions(["costs \\$5 or \\${x}", "b"])')
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "a type that is named like a Groovy default import or a java.util class compiles, and a boolean and an int field implement an interface"() {
        given:
        def schema = '''interface Flagged {
  active: Boolean!
  count: Int!
  maybe: Int
}

type Item implements Flagged {
  active: Boolean!
  count: Int!
  maybe: Int
  closure: Closure
  binding: Binding!
  range: Range
  file: File!
  url: [URL!]
  date: Date
  script: Script
  tuple: Tuple
  map: Map
  names: [Set!]!
}

type Closure { id: ID! }
type Binding { id: ID! }
type Range { id: ID! }
type File { id: ID! }
type URL { id: ID! }
type Date { id: ID! }
type Script { id: ID! }
type Tuple { id: ID! }
type Map { id: ID! }
type Set { id: ID! }
type Query { item: Item }
'''

        expect:
        new GroovyInMemoryCompiler().assertCompiles(generate(schema))
        new GroovyInMemoryCompiler().assertCompiles(generate(schema, base().modelStyle(ModelStyle.BEAN).build()))
    }

    def "a String property covariantly implements an interface property mapped to CharSequence"() {
        given:
        def schema = '''
type Query { item: Item }
interface Node { value: String }
type Item implements Node { value: String! }
'''
        def files = generate(schema, base().typeMappings(['Node.value': 'java.lang.CharSequence']).build())

        expect:
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    static final String PETS = 'type Pet { name: String! nickname: String }\ntype Query { pets: [Pet!]! }\n'

    def "a Groovy input is built through a no-arg constructor, so the package that holds it is not null-marked"() {
        given:
        def files = generate(PETS + 'input PetInput { name: String! nickname: String }\n', base().build())

        expect:
        files.find { it.path() == 'com/example/model/PetInput.groovy' }.content().contains('@Nullable String nickname')
        files.find { it.path() == 'com/example/model/package-info.groovy' }.content() == 'package com.example.model;\n'
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "with the JSpecify annotation the model package is null-marked, in a package-info.groovy that compiles"() {
        given:
        def files = generate(PETS, base().nullableAnnotation('org.jspecify.annotations.Nullable').build())

        expect:
        files.find { it.path() == 'com/example/model/package-info.groovy' }.content() ==
                '@NullMarked\npackage com.example.model;\n\nimport org.jspecify.annotations.NullMarked;\n'
        files.find { it.path() == 'com/example/resolver/package-info.groovy' }.content() == 'package com.example.resolver;\n'
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "a mapped nested type in a nullable position compiles in Groovy with the JSpecify annotation"() {
        given:
        def files = generate('scalar Mode\ntype Pet { state: Mode! maybe: Mode all: [Mode] }\n',
                base().typeMappings([Mode: 'java.lang.Thread.State']).nullableAnnotation('org.jspecify.annotations.Nullable').build())
        def pet = files.find { it.path() == 'com/example/model/Pet.groovy' }.content()

        expect:
        !(pet =~ /Thread\.\s*@Nullable/)
        pet =~ /@Nullable Thread\.\s*State maybe/
        pet =~ /List<@Nullable Thread\.\s*State> all/
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "the default nullable annotation of Groovy is the declaration annotation of Micronaut, with no JSpecify type annotation and no @NullMarked, which Groovy's Java stubs need"() {
        given:
        def files = generate(SCHEMA, base().build())

        expect:
        Options.defaultNullableAnnotation(Language.GROOVY, Mode.SERVER) == 'io.micronaut.core.annotation.Nullable'
        files.find { it.path() == 'com/example/model/Book.groovy' }.content().contains('import io.micronaut.core.annotation.Nullable;')
        files.find { it.path() == 'com/example/model/package-info.groovy' }.content() == 'package com.example.model;\n'
        files.every { !it.content().contains('NullMarked') && !it.content().contains('org.jspecify') }
        new GroovyInMemoryCompiler().assertCompiles(files)
    }

    def "with modelStyle BEAN the Groovy model package is not null-marked"() {
        given:
        def files = generate(SCHEMA, base().modelStyle(ModelStyle.BEAN).typeMappings([Instant: 'java.time.Instant']).build())

        expect:
        files.find { it.path() == 'com/example/model/package-info.groovy' }.content() == 'package com.example.model;\n'
        files.find { it.path() == 'com/example/model/Book.groovy' }.content().contains('@Nullable String subtitle')
    }

    def "groovyc 4 compiles a native record, sealed permits and non-sealed with a type-use annotation and Javadoc, which the emitter does not need for the models"() {
        given:
        def files = [
                new GeneratedFile('com/example/Shape.groovy', 'package com.example\n\nimport groovy.transform.CompileStatic\n\n@CompileStatic\n' +
                        'sealed interface Shape permits Circle, Square {\n}\n'),
                new GeneratedFile('com/example/Circle.groovy', 'package com.example\n\nimport groovy.transform.CompileStatic\n' +
                        'import io.micronaut.core.annotation.Nullable\n\n/**\n * A circle.\n *\n * @param radius The radius.\n */\n@CompileStatic\n' +
                        'record Circle(@Nullable Double radius, List<@Nullable String> labels) implements Shape {\n}\n'),
                new GeneratedFile('com/example/Square.groovy', 'package com.example\n\nimport groovy.transform.CompileStatic\n\n@CompileStatic\n' +
                        'non-sealed interface Square extends Shape {\n}\n')]
        def loader = new GroovyInMemoryCompiler().load(files)
        def circle = loader.loadClass('com.example.Circle')

        expect:
        circle.isRecord()
        loader.loadClass('com.example.Shape').isSealed()
        loader.loadClass('com.example.Shape').permittedSubclasses*.simpleName == ['Circle', 'Square']
        !loader.loadClass('com.example.Square').isSealed()
        circle.recordComponents[0].annotatedType.isAnnotationPresent(io.micronaut.core.annotation.Nullable)
    }

    def "no Java file is written, and every file is Groovy source of the packages of the options"() {
        given:
        def files = generate(SCHEMA, base().typeMappings([Instant: 'java.time.Instant']).build())

        expect:
        files.findAll { !it.resource }.every { it.path().endsWith('.groovy') }
        files.findAll { !it.resource }.every { it.content().contains('@CompileStatic') || it.path().endsWith('package-info.groovy') }
        files.findAll { !it.resource }*.path() == files.findAll { !it.resource }*.path().sort()
    }

    def "the Groovy emitter is the one that the generator picks for the language, and it writes the output of the Java emitter's IR"() {
        expect:
        Emitters.forLanguage(Language.GROOVY).language == Language.GROOVY
        Emitters.forLanguage(Language.JAVA).language == Language.JAVA
    }

    def "client mode is Java only"() {
        when:
        def errors = Options.builder().packageName('com.example').language(Language.GROOVY).mode(Mode.CLIENT).build().validate()

        then:
        errors*.code().contains(Diagnostic.INVALID_OPTION_COMBINATION)
    }

    private ClassLoader load() {
        new GroovyInMemoryCompiler().load(generate(SCHEMA, base().interfaceTypes(['@open']).resolverFields(['Book.summary', 'Book.reviews', 'Book.related']).inputOmission(InputOmission.ARGUMENT_VALUE)
                .typeMappings([Instant: 'java.time.Instant']).build()))
    }

    private List<GeneratedFile> generate(String schema, Options options = base().typeMappings([Instant: 'java.time.Instant']).build()) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), schema)
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty(): result.diagnostics().toString()
        result.files()
    }

    def "a type-name suffix names an open interface by its schema name"() {
        given:
        def files = generate(SCHEMA, base().interfaceTypes(['@open']).typeNameSuffix('Dto').build())
        def note = files.find { it.path() == 'com/example/model/NoteDto.groovy' }.content()

        expect:
        note =~ /@GraphQLType\(\s*name = "Note"\s*\)/
        note.contains('interface NoteDto')
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example').language(Language.GROOVY)
    }
}
