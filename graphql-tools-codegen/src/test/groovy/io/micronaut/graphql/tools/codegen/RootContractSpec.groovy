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

class RootContractSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''"A book."
type Book {
  id: ID!
  title: String!
}

input BookInput {
  title: String!
}

type Query {
  "Finds a book."
  book(id: ID!, language: String): Book
  books(first: Int!, after: String, ids: [ID!], tags: [String]): [Book!]!
  version: Int!
  ratio(scale: Float, strict: Boolean!): Float
}

type Mutation {
  addBook(input: BookInput!): Book!
  oldAdd(title: String!): Book @deprecated(reason: "Use addBook.")
}

type Subscription {
  bookAdded(genre: String): Book!
  book(id: ID!): Book
  ticks: [Int]
}
'''

    def "the per-field contracts of a query, a mutation and a subscription match the golden snapshot and compile"() {
        given:
        def files = generate(options())

        expect:
        new GoldenFiles().assertMatches('root-contracts-per-field-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the per-type contracts match the golden snapshot and compile"() {
        given:
        def files = generate(options().toBuilder().rootContracts(RootContracts.PER_TYPE).build())

        expect:
        new GoldenFiles().assertMatches('root-contracts-per-type-java', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "NONE generates no contract and no resolver package"() {
        given:
        def files = generate(options().toBuilder().rootContracts(RootContracts.NONE).build())

        expect:
        files.every { !it.path().contains('/resolver/') }
        files*.path().sort() == generate(options()).findAll { !it.path().contains('/resolver/') }*.path().sort()
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the same field name on Query and Subscription gives two contracts, each extending its own marker"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(options()))
        def query = loader.loadClass('com.example.resolver.BookQueryResolver')
        def subscription = loader.loadClass('com.example.resolver.BookSubscriptionResolver')

        expect:
        query.interfaces*.name == ['io.micronaut.graphql.tools.resolver.QueryResolver']
        subscription.interfaces*.name == ['io.micronaut.graphql.tools.resolver.SubscriptionResolver']
        query.declaredMethods*.name == ['book']
        subscription.declaredMethods*.name == ['book']
        subscription.declaredMethods[0].returnType.name == 'org.reactivestreams.Publisher'
    }

    def "a contract is never sealed, carries no bean stereotype and no schema coordinate annotation"() {
        given:
        def files = generate(options())
        def contract = files.find { it.path() == 'com/example/resolver/BookQueryResolver.java' }.content()

        expect:
        files.findAll { it.path().contains('/resolver/') && !it.path().endsWith('package-info.java') }.every {
            !it.content().contains('sealed') && !it.content().contains('@Singleton') && !it.content().contains('GraphQLSchemaCoordinate') &&
                    !it.content().contains('GraphQLRootResolver')
        }
        contract.contains('public interface BookQueryResolver extends QueryResolver')
    }

    def "a method is named by its field, with the arguments in schema order and boxed when nullable"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def result = ClientCompilation.server(work, generate(options()), [:], schemaDir)

        expect:
        result.success
        def loader = result.loader()
        def books = loader.loadClass('com.example.resolver.BooksQueryResolver').declaredMethods[0]
        books.name == 'books'
        books.parameters*.name == ['first', 'after', 'ids', 'tags']
        books.parameterTypes == [int, String, List, List] as Class[]
        books.returnType == List
        def ratio = loader.loadClass('com.example.resolver.RatioQueryResolver').declaredMethods[0]
        ratio.parameterTypes == [Double, boolean] as Class[]
        ratio.returnType == Double
        loader.loadClass('com.example.resolver.VersionQueryResolver').declaredMethods[0].returnType == int
        loader.loadClass('com.example.resolver.TicksSubscriptionResolver').declaredMethods[0].genericReturnType.typeName ==
                'org.reactivestreams.Publisher<java.util.List<java.lang.Integer>>'
    }

    def "the parameter names of every contract method equal the SDL argument names"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def generator = generator(options())
        def ir = generator.toIr().ir()
        def result = ClientCompilation.server(work, generator.generate().files(), [:], schemaDir)

        expect:
        result.success
        ir.contracts().every { contract ->
            def type = result.loader().loadClass(contract.names().packageName() + '.' + contract.names().simpleName())
            contract.methods().every { method ->
                def reflected = type.declaredMethods.find { it.name == method.name() }
                reflected.parameters*.name == method.arguments()*.sdlName()
            }
        }
    }

    def "one bean implements several contracts and binds in strict mode, and its public helpers are no candidates"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def bean = '''package com.example.service;

import com.example.resolver.*;
import jakarta.inject.Singleton;
import java.util.List;
import org.reactivestreams.Publisher;

@Singleton
public class Shelf implements BookQueryResolver, BooksQueryResolver, VersionQueryResolver, BookSubscriptionResolver, AddBookMutationResolver {

    @Override public com.example.model.Book book(String id, String language) { return null; }
    @Override public List<com.example.model.Book> books(int first, String after, List<String> ids, List<String> tags) { return List.of(); }
    @Override public int version() { return 1; }
    @Override public Publisher<com.example.model.Book> book(String id) { return null; }
    @Override public com.example.model.Book addBook(com.example.model.BookInput input) { return null; }

    public String describe() { return "helper"; }
    public String describe(String a, String b) { return a + b; }
}
'''
        def result = ClientCompilation.server(work, generate(options()), ['com/example/service/Shelf.java': bean], schemaDir)

        expect:
        result.success
        result.errors.empty
    }

    def "a keyword field name fails with a diagnostic and generates nothing"() {
        given:
        def schema = dir.resolve('keyword.graphqls')
        Files.writeString(schema, 'type Query { class: String  ok(default: Int): String }\n')
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(schema).withOutputDirectory(dir.resolve('out'))
                .withOptions(options()).build().generate()

        expect:
        result.files().empty
        result.diagnostics().findAll { it.code() == Diagnostic.RESERVED_NAME }.size() == 2
        result.diagnostics()*.message().any { it.contains('class is a Java keyword') }
    }

    def "the output is identical for every order of the schema files"() {
        given:
        def files = [write('a.graphqls', SCHEMA), write('b.graphqls', 'extend type Query { later(id: ID!): String }\n')]

        expect:
        Determinism.assertDeterministic(files) { order -> GraphQLCodeGenerator.builder().withSchemaFiles(*order)
                .withOutputDirectory(dir.resolve('out')).withOptions(options()).build().generate().files() }
    }

    private static Options options() {
        Options.builder().packageName('com.example').build()
    }

    private GraphQLCodeGenerator generator(Options options) {
        GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', SCHEMA)).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build()
    }

    private List<GeneratedFile> generate(Options options) {
        def result = generator(options).generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }
}
