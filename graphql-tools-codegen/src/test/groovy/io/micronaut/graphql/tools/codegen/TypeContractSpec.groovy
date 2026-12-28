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
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class TypeContractSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''directive @priced on FIELD_DEFINITION

"A book."
type Book {
  id: ID!
  title: String!
  author: Author
  reviews(first: Int = 10, after: String, minStars: Int! = 1): [Review!]!
  pages(source: Int!): Int!
  "The price tag."
  price: Float @priced
}

type Author {
  id: ID!
  name: String!
  books(first: Int): [Book!]!
}

type Review {
  stars: Int!
}

type Query {
  book(id: ID!): Book
}
'''

    static final String NODES = '''interface Node {
  id: ID!
  label(language: String): String
  rank: Int!
}

type Page implements Node {
  id: ID!
  label(language: String): String
  rank: Int!
  body: String
}

type Query {
  node(id: ID!): Node
}
'''

    def "the per-type contracts match the golden snapshot, compile, and keep the fields out of the record"() {
        given:
        def files = generate(SCHEMA, options())

        expect:
        new GoldenFiles().assertMatches('type-contracts-per-type-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the per-field contracts match the golden snapshot and compile"() {
        given:
        def files = generate(SCHEMA, options().toBuilder().typeContracts(TypeContracts.PER_FIELD).build())

        expect:
        new GoldenFiles().assertMatches('type-contracts-per-field-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "one schema produces a contract method and no record component for the same field"() {
        given:
        def files = generate(SCHEMA, options().toBuilder().resolverFields(['Book.author', 'Author']).build())
        def book = files.find { it.path() == 'com/example/model/Book.java' }.content()
        def author = files.find { it.path() == 'com/example/model/Author.java' }.content()
        def bookContract = files.find { it.path() == 'com/example/resolver/BookResolver.java' }.content()
        def authorContract = files.find { it.path() == 'com/example/resolver/AuthorResolver.java' }.content()

        expect:
        !book.contains('author')
        !book.contains('reviews')
        book.contains('String title')
        bookContract.contains('author(Book source)')
        bookContract.contains('reviews(Book source')
        bookContract.contains('public interface BookResolver extends TypeResolver<Book>')
        !author.contains('name')
        !author.contains('books')
        authorContract.contains('name(Author source)')
        authorContract.contains('books(Author source')
    }

    def "NONE generates no type contract and the fields with arguments stay out of the record"() {
        given:
        def files = generate(SCHEMA, options().toBuilder().typeContracts(TypeContracts.NONE).build())

        expect:
        files.every { !it.path().endsWith('/BookResolver.java') && !it.path().endsWith('/AuthorResolver.java') }
        !files.find { it.path() == 'com/example/model/Book.java' }.content().contains('reviews')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "parameterizedFieldResolvers false leaves the fields with arguments to the application"() {
        given:
        def files = generate(SCHEMA, options().toBuilder().parameterizedFieldResolvers(false).build())

        expect:
        files.every { !it.path().endsWith('/BookResolver.java') && !it.path().endsWith('/AuthorResolver.java') }
    }

    def "an argument with a default value is nullable, a source parameter that clashes with an argument is renamed"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def result = ClientCompilation.server(work, generate(SCHEMA, options()), [:], schemaDir)

        expect:
        result.success
        def loader = result.loader()
        def reviews = loader.loadClass('com.example.resolver.BookResolver').declaredMethods.find { it.name == 'reviews' }
        reviews.parameterTypes == [loader.loadClass('com.example.model.Book'), Integer, String, Integer] as Class[]
        reviews.parameters*.name == ['source', 'first', 'after', 'minStars']
        def pages = loader.loadClass('com.example.resolver.BookResolver').declaredMethods.find { it.name == 'pages' }
        pages.parameters*.name == ['_source', 'source']
        pages.parameterTypes[1] == int
    }

    def "a bean that implements a type contract binds with strict precedence, because the field is absent from the model"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def bean = '''package com.example.service;

import com.example.model.*;
import com.example.resolver.*;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
public class Shelf implements BookResolver {

    @Override public List<Review> reviews(Book source, Integer first, String after, Integer minStars) { return List.of(); }
    @Override public int pages(Book _source, int source) { return 0; }
    public String describe() { return "helper"; }
}
'''
        def result = ClientCompilation.server(work, generate(SCHEMA, options()), ['com/example/service/Shelf.java': bean], schemaDir)

        expect:
        result.errors.empty
        result.success
    }

    def "an interface contract resolves a field once for every implementation"() {
        given:
        def files = generate(NODES, options().toBuilder().interfaceContracts(true).build())

        expect:
        new GoldenFiles().assertMatches('type-contracts-interface-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
        files.find { it.path() == 'com/example/resolver/NodeResolver.java' }.content().contains('TypeResolver<Node>')
        !files.any { it.path() == 'com/example/resolver/PageResolver.java' }
        !files.find { it.path() == 'com/example/model/Page.java' }.content().contains('label')
    }

    def "without interface contracts each implementation has its own contract"() {
        given:
        def files = generate(NODES, options())

        expect:
        files.any { it.path() == 'com/example/resolver/PageResolver.java' }
        !files.any { it.path() == 'com/example/resolver/NodeResolver.java' }
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "resolverFields keep a component required by an implemented interface accessor"() {
        given:
        def schema = 'interface Node { id: ID! }\ntype Product implements Node { id: ID! }\ntype Query { product: Product }\n'
        def files = generate(schema, options().toBuilder().resolverFields(['Product.id']).interfaceContracts(false).build())
        def product = files.find { it.path() == 'com/example/model/Product.java' }.content()

        expect:
        new JavaInMemoryCompiler().assertCompiles(files)
        product.contains('String id')
    }

    def "a fully resolver-backed open model keeps its introspection annotations"() {
        given:
        def schema = 'type Book { id: ID! title: String! }\ntype Query { book: Book }\n'
        def files = generate(schema, options().toBuilder().interfaceTypes(['Book']).resolverFields(['Book']).build())
        def book = files.find { it.path() == 'com/example/model/Book.java' }.content()

        expect:
        book.contains('@Introspected')
        book.contains('@AccessorsStyle')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "a lowercase type name stays a source class name in its resolver contract"() {
        given:
        def schema = 'type product { id: ID! }\ntype Query { product: product }\n'
        def files = generate(schema, options().toBuilder().typeContracts(TypeContracts.PER_TYPE).resolverFields(['product.id']).build())

        expect:
        new JavaInMemoryCompiler().assertCompiles(files)
        files.find { it.path() == 'com/example/resolver/productResolver.java' }.content().contains('TypeResolver<product>')
    }

    def "a resolverFields entry that matches nothing is a warning, and a malformed entry is an error"() {
        given:
        def schema = write('schema.graphqls', SCHEMA)
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(options().toBuilder().resolverFields(['Book.nothing', '@priced', 'Missing']).build()).build().generate()

        expect:
        result.diagnostics().findAll { it.code() == Diagnostic.UNUSED_RESOLVER_FIELD }*.optionName() == ['resolverFields.0', 'resolverFields.2']
        !result.files().find { it.path() == 'com/example/model/Book.java' }.content().contains('price')

        when:
        def bad = options().toBuilder().resolverFields(['Book.a.b']).build().validate()

        then:
        bad*.code() == [Diagnostic.INVALID_OPTION_VALUE]

        when:
        def combined = options().toBuilder().typeContracts(TypeContracts.NONE).resolverFields(['Book']).build().validate()

        then:
        combined*.code() == [Diagnostic.INVALID_OPTION_COMBINATION]
    }

    def "the output is identical for every order of the schema files"() {
        given:
        def files = [write('a.graphqls', SCHEMA), write('b.graphqls', 'extend type Book { more(id: ID!): String }\n')]

        expect:
        Determinism.assertDeterministic(files) { order -> GraphQLCodeGenerator.builder().withSchemaFiles(*order)
                .withOutputDirectory(dir.resolve('out')).withOptions(options()).build().generate().files() }
    }

    def "typeContractNameTemplate names the per-type contracts, and a suffix applies to the models only"() {
        given:
        def files = generate(SCHEMA, options().toBuilder().typeContractNameTemplate('{Type}Fields').typeNameSuffix('Dto').build())
        def paths = files*.path()

        expect:
        paths.containsAll(['com/example/resolver/BookFields.java', 'com/example/resolver/AuthorFields.java',
                           'com/example/model/BookDto.java', 'com/example/model/AuthorDto.java'])
        !paths.any { it.endsWith('/BookResolver.java') || it.endsWith('/BookDtoResolver.java') }
        files.find { it.path() == 'com/example/resolver/BookFields.java' }.content()
                .contains('public interface BookFields extends TypeResolver<BookDto>')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "typeContractNameTemplate with Type and Field names the per-field contracts"() {
        given:
        def files = generate(SCHEMA, options().toBuilder().typeContracts(TypeContracts.PER_FIELD)
                .typeContractNameTemplate('Resolve{Type}{Field}').build())
        def paths = files*.path()

        expect:
        paths.containsAll(['com/example/resolver/ResolveBookReviews.java', 'com/example/resolver/ResolveBookPages.java',
                           'com/example/resolver/ResolveAuthorBooks.java'])
        !paths.any { it.endsWith('/BookReviewsResolver.java') }
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the type contract template has the grammar of contractNameTemplate"() {
        expect:
        options().toBuilder().typeContractNameTemplate(template).typeContracts(contracts).build().validate()*.optionName() == names

        where:
        template         | contracts                | names
        '{Type}Fields'   | TypeContracts.PER_TYPE   | []
        '{Type}{Field}'  | TypeContracts.PER_FIELD  | []
        '{Type}{Field}'  | TypeContracts.PER_TYPE   | ['typeContractNameTemplate']
        '{Typo}Resolver' | TypeContracts.PER_TYPE   | ['typeContractNameTemplate']
        '1{Type}'        | TypeContracts.PER_TYPE   | ['typeContractNameTemplate']
        '{Operation}'    | TypeContracts.PER_TYPE   | ['typeContractNameTemplate']
    }

    def "two type contracts with one name in one package are a name-collision that names both types"() {
        when:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', SCHEMA))
                .withOutputDirectory(dir.resolve('out')).withOptions(options().toBuilder().typeContractNameTemplate('Shared').build())
                .build().generate()
        def errors = result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        errors*.code() == [Diagnostic.NAME_COLLISION]
        errors[0].message().contains("the resolver contract of the object type 'Book'")
        errors[0].message().contains("the resolver contract of the object type 'Author'")
        errors[0].message().startsWith('Two schema elements generate the class com.example.resolver.Shared:')
    }

    def "a model and a contract with one name collide in a shared package and never in different packages"() {
        given:
        def schema = 'type Book { id: ID! title(upper: Boolean): String }\ntype BookResolver { id: ID! }\ntype Query { book: Book  r: BookResolver }\n'
        def shared = options().toBuilder().modelPackage('com.example.all').resolverPackage('com.example.all').build()

        when:
        def clash = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(shared).build().generate()

        then:
        clash.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }*.code() == [Diagnostic.NAME_COLLISION]
        clash.diagnostics()[0].message().contains("the object type 'BookResolver'")
        clash.diagnostics()[0].message().contains("the resolver contract of the object type 'Book'")

        expect:
        generate(schema, options()).find { it.path() == 'com/example/model/BookResolver.java' } != null
    }

    private static Options options() {
        Options.builder().packageName('com.example').build()
    }

    private List<GeneratedFile> generate(String schema, Options options) {
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', schema))
                .withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }
}
