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

import io.micronaut.graphql.tools.codegen.golden.GoldenFiles
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path

class ReturnOptionsSpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''directive @slow on FIELD_DEFINITION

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

    @Unroll
    def "#name matches the golden snapshot and compiles"() {
        given:
        def files = generate(options)

        expect:
        new GoldenFiles().assertMatches('return-options-' + name, files.findAll { it.path().contains('/resolver/') })
        new JavaInMemoryCompiler().assertCompiles(files)

        where:
        name                 | options
        'default'            | base().build()
        'completion-stage'   | base().resolverReturnType('COMPLETION_STAGE').build()
        'class'              | base().resolverReturnType('reactor.core.publisher.Mono').build()
        'environment'        | base().environmentParameter(true).build()
        'data-loader'        | base().dataLoaderParameters(['Query.book': 'bookLoader<String, Book>', 'Book.reviews': 'reviewLoader<Long, Review>'])
                .environmentParameter(true).build()
        'throws'             | base().throwsException(true).build()
        'optional'           | base().optionalForNullable(true).build()
        'data-fetcher-result' | base().dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews[]', 'Book.editors[]']).build()
        'combined'           | base().resolverReturnType('COMPLETION_STAGE').environmentParameter(true).throwsException(true)
                .optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews']).build()
    }

    def "a plain contract returns the value itself and takes no environment"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(base().build()))
        def method = loader.loadClass('com.example.resolver.BookQueryResolver').declaredMethods[0]

        expect:
        method.returnType.name == 'com.example.model.Book'
        method.parameterTypes*.name == ['java.lang.String']
        method.exceptionTypes.length == 0
    }

    def "each option changes the reflected signature as documented"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(options))
        def method = loader.loadClass(type).declaredMethods.find { it.name == name }

        expect:
        method.genericReturnType.typeName.replaceAll(/@[\w.]+ /, '') == returns
        method.parameterTypes*.simpleName == parameters
        method.exceptionTypes*.simpleName == exceptions

        where:
        options | type | name | returns | parameters | exceptions
        base().resolverReturnType('COMPLETION_STAGE').build() | 'com.example.resolver.VersionQueryResolver' | 'version' |
                'java.util.concurrent.CompletionStage<java.lang.Integer>' | [] | []
        base().resolverReturnType('reactor.core.publisher.Mono').build() | 'com.example.resolver.BooksQueryResolver' | 'books' |
                'reactor.core.publisher.Mono<java.util.List<com.example.model.Book>>' | ['Integer'] | []
        base().asyncResolverFields(['@slow']).build() | 'com.example.resolver.NoteQueryResolver' | 'note' |
                'java.util.concurrent.CompletionStage<java.lang.String>' | [] | []
        base().asyncResolverFields(['@slow']).build() | 'com.example.resolver.VersionQueryResolver' | 'version' | 'int' | [] | []
        base().environmentParameter(true).build() | 'com.example.resolver.BooksQueryResolver' | 'books' |
                'java.util.List<com.example.model.Book>' | ['Integer', 'DataFetchingEnvironment'] | []
        base().environmentParameter(true).build() | 'com.example.resolver.BookResolver' | 'reviews' |
                'java.util.List<com.example.model.Review>' | ['Book', 'Integer', 'DataFetchingEnvironment'] | []
        base().dataLoaderParameters(['Book.reviews': 'reviewLoader<Long, Review>']).environmentParameter(true).build() |
                'com.example.resolver.BookResolver' | 'reviews' | 'java.util.List<com.example.model.Review>' |
                ['Book', 'Integer', 'DataLoader', 'DataFetchingEnvironment'] | []
        base().throwsException(true).build() | 'com.example.resolver.VersionQueryResolver' | 'version' | 'int' | [] | ['Exception']
        base().optionalForNullable(true).build() | 'com.example.resolver.BookQueryResolver' | 'book' |
                'java.util.Optional<com.example.model.Book>' | ['String'] | []
        base().optionalForNullable(true).build() | 'com.example.resolver.BooksQueryResolver' | 'books' |
                'java.util.List<com.example.model.Book>' | ['Integer'] | []
        base().dataFetcherResultFields(['Query.book']).build() | 'com.example.resolver.BookQueryResolver' | 'book' |
                'graphql.execution.DataFetcherResult<com.example.model.Book>' | ['String'] | []
        base().dataFetcherResultFields(['Query.books[]']).build() | 'com.example.resolver.BooksQueryResolver' | 'books' |
                'java.util.List<graphql.execution.DataFetcherResult<com.example.model.Book>>' | ['Integer'] | []
        base().optionalForNullable(true).dataFetcherResultFields(['Query.book']).build() | 'com.example.resolver.BookQueryResolver' | 'book' |
                'graphql.execution.DataFetcherResult<java.util.Optional<com.example.model.Book>>' | ['String'] | []
        base().resolverReturnType('COMPLETION_STAGE').optionalForNullable(true).dataFetcherResultFields(['Book.editors[]']).build() |
                'com.example.resolver.BookResolver' | 'editors' |
                'java.util.concurrent.CompletionStage<java.util.Optional<java.util.List<graphql.execution.DataFetcherResult<java.lang.String>>>>' |
                ['Book', 'Integer'] | []
    }

    def "the loader parameter keeps its key and value types and a field without the option keeps its signature"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(base().dataLoaderParameters(['Book.reviews': 'reviewLoader<Long, Review>']).build()))
        def reviews = loader.loadClass('com.example.resolver.BookResolver').declaredMethods.find { it.name == 'reviews' }
        def editors = loader.loadClass('com.example.resolver.BookResolver').declaredMethods.find { it.name == 'editors' }

        expect:
        reviews.genericParameterTypes*.typeName == ['com.example.model.Book', 'java.lang.Integer',
                'org.dataloader.DataLoader<java.lang.Long, com.example.model.Review>']
        editors.parameterTypes*.simpleName == ['Book', 'Integer']
    }

    @Unroll
    def "the loader entry #entries fails the generation with invalid-option-value"() {
        when:
        def diagnostics = Options.builder().packageName('com.example').dataLoaderParameters(entries).build()
        def generator = GraphQLCodeGenerator.builder().withSchemaFiles(Files.writeString(dir.resolve('schema.graphqls'), SCHEMA))
                .withOutputDirectory(dir.resolve('out')).withOptions(diagnostics).build()
        def errors = generator.generate().diagnostics().findAll { it.isError() }

        then:
        errors*.code() == ['invalid-option-value']
        errors[0].message().contains(entries.keySet().first())

        where:
        entries << [['Book.reviews': 'reviewLoader<Long, Nope>'], ['Book.title': 'titleLoader<Long, Review>'],
                    ['Book.reviews': 'first<Long, Review>']]
    }

    def "a subscription keeps its own return type and ignores the resolver return options"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(base().resolverReturnType('COMPLETION_STAGE').optionalForNullable(true)
                .subscriptionReturnType('reactor.core.publisher.Flux').build()))
        def method = loader.loadClass('com.example.resolver.TicksSubscriptionResolver').declaredMethods[0]

        expect:
        method.genericReturnType.typeName == 'reactor.core.publisher.Flux<java.lang.Integer>'
    }

    def "asyncResolverFields selects a deprecated field with @deprecated"() {
        given:
        def schema = 'type Query { old: String @deprecated(reason: "x")  current: String }\n'
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('old.graphqls', schema)).withOutputDirectory(dir.resolve('out'))
                .withOptions(base().asyncResolverFields(['@deprecated']).build()).build().generate()

        expect:
        result.diagnostics().empty
        result.files().find { it.path().endsWith('OldQueryResolver.java') }.content().contains('CompletionStage<@Nullable String> old()')
        result.files().find { it.path().endsWith('CurrentQueryResolver.java') }.content().contains('@Nullable String current()')
    }

    def "the environment parameter gets another name when an argument takes it"() {
        given:
        def schema = 'type Query { find(environment: String, _environment: Int): String }\n'
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('clash.graphqls', schema)).withOutputDirectory(dir.resolve('out'))
                .withOptions(base().environmentParameter(true).build()).build().generate()
        def contract = result.files().find { it.path().endsWith('FindQueryResolver.java') }.content()

        expect:
        contract.contains('DataFetchingEnvironment __environment')
    }

    def "a loader entry that names a mapped custom scalar takes the class that typeMappings gives it"() {
        given:
        def schema = 'scalar Date\ntype Query { events(day: Date): [String!]! }\n'
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('scalar.graphqls', schema)).withOutputDirectory(dir.resolve('out'))
                .withOptions(base().typeMappings([Date: 'java.time.LocalDate']).dataLoaderParameters(['Query.events': 'dayLoader<Date, String>']).build())
                .build().generate()
        def contract = result.files().find { it.path().endsWith('EventsQueryResolver.java') }.content()

        expect:
        result.diagnostics().findAll { it.isError() }.empty
        contract.contains('DataLoader<LocalDate, String> dayLoader')
        !contract.contains('com.example.model.Date')
        new JavaInMemoryCompiler().assertCompiles(result.files())
    }

    def "the injected parameters keep clear of a loader that is named source or environment"() {
        given:
        def files = generate(base().dataLoaderParameters(['Book.reviews': 'source<Long, Review>', 'Book.editors': 'environment<Long, Review>'])
                .environmentParameter(true).build())
        def contract = files.find { it.path().endsWith('BookResolver.java') }.content()

        expect:
        contract.contains('reviews(Book _source, @Nullable Integer first, DataLoader<Long, Review> source, DataFetchingEnvironment environment)')
        contract.replaceAll(/\s+/, ' ').contains('editors(Book source, @Nullable Integer first, DataLoader<Long, Review> environment, DataFetchingEnvironment _environment)')
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "a contract with each return wrapper binds in strict mode"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def result = ClientCompilation.server(work, generate(options), ['com/example/service/Shelf.java': bean], schemaDir)

        expect:
        result.errors.empty
        result.success

        where:
        options | bean
        base().build() | shelf('', false, false)
        base().resolverReturnType('COMPLETION_STAGE').build() | shelf('java.util.concurrent.CompletionStage<%s>', false, false)
        base().resolverReturnType('reactor.core.publisher.Mono').build() | shelf('reactor.core.publisher.Mono<%s>', false, false)
        base().environmentParameter(true).throwsException(true).build() | shelf('', true, true)
        base().optionalForNullable(true).build() | shelf('', false, false, 'optional')
        base().dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews[]']).build() | shelf('', false, false, 'result')
    }

    def "the combined options bind in strict mode"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def options = base().resolverReturnType('COMPLETION_STAGE').environmentParameter(true).throwsException(true)
                .optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews']).build()
        def result = ClientCompilation.server(work, generate(options), ['com/example/service/Shelf.java': combinedShelf()], schemaDir)

        expect:
        result.errors.empty
        result.success
    }

    def "a generated contract with each return wrapper executes against the engine"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA.replace('type Subscription {\n  ticks: Int!\n}\n', ''))
        def options = base().resolverReturnType('COMPLETION_STAGE').environmentParameter(true).throwsException(true)
                .optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]', 'Book.reviews']).build()
        def generated = generate(options).findAll { !it.path().contains('Ticks') }
        def result = ClientCompilation.server(work, generated, ['com/example/service/Shelf.java': executableShelf(), 'com/example/service/Models.java': MODELS], schemaDir)
        assert result.success: result.toString()
        def urls = [result.classes.toUri().toURL()] + System.getProperty('java.class.path').split(File.pathSeparator).collect { new File(it).toURI().toURL() }
        def loader = new URLClassLoader(urls as URL[], ClassLoader.platformClassLoader)
        def contextLoader = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').builder().classLoader(loader)
                .properties(['micronaut.graphql.tools.schema.locations'    : ['file:' + schemaDir.resolve('schema.graphqls')],
                             'micronaut.graphql.tools.allow.inert-directives': ['slow']]).start()

        when:
        def engine = context.getBean(loader.loadClass('graphql.GraphQL'))
        def data = engine.execute('{ book(id: "1") { title reviews(first: 2) { stars } editors(first: 1) rating(scale: 2) } '
                + 'books(first: 2) { title } version note }').toSpecification()

        then:
        data.errors == null
        data.data == [book: [title: 'T1', reviews: [[stars: 5]], editors: ['e'], rating: 4], books: [[title: 'A'], [title: 'B']],
                      version: 7, note: null]

        cleanup:
        context?.close()
        Thread.currentThread().contextClassLoader = contextLoader
    }

    def "an invalid return option is a diagnostic that names the option"() {
        expect:
        base().resolverReturnType(value).build().validate()*.optionName() == ['resolverReturnType']

        where:
        value << ['plain', 'Mono', 'com.example.', 'com..Mono', '1.Mono', '']
    }

    def "an invalid combination or selector is a diagnostic"() {
        expect:
        options.validate()*.code() == codes
        options.validate()*.optionName() == names

        where:
        options | codes | names
        base().resolverReturnType('COMPLETION_STAGE').asyncResolverFields(['Query']).build() | [Diagnostic.INVALID_OPTION_COMBINATION] | ['asyncResolverFields']
        base().asyncResolverFields(['Book.a.b']).build() | [Diagnostic.INVALID_OPTION_VALUE] | ['asyncResolverFields.0']
        base().dataFetcherResultFields(['Book']).build() | [Diagnostic.INVALID_OPTION_VALUE] | ['dataFetcherResultFields.0']
        base().dataFetcherResultFields(['@slow']).build() | [Diagnostic.INVALID_OPTION_VALUE] | ['dataFetcherResultFields.0']
        base().language(Language.KOTLIN).kotlinSuspend(true).resolverReturnType('COMPLETION_STAGE').build() | [Diagnostic.INVALID_OPTION_COMBINATION] | ['kotlinSuspend']
        base().language(Language.KOTLIN).kotlinSuspend(true).environmentParameter(true).optionalForNullable(true).build() | [] | []
    }

    def "a list selector on a field that is not a list is an error, an entry that matches nothing is a warning"() {
        given:
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', SCHEMA)).withOutputDirectory(dir.resolve('out'))
                .withOptions(base().dataFetcherResultFields(['Query.book[]', 'Book.nothing', 'Subscription.ticks'])
                        .asyncResolverFields(['Missing', 'Query.missing']).build()).build().generate()

        expect:
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }*.optionName() == ['dataFetcherResultFields.0', 'dataFetcherResultFields.2']
        result.diagnostics().findAll { it.code() == Diagnostic.UNUSED_DATA_FETCHER_RESULT_FIELD }*.optionName() == ['dataFetcherResultFields.1']
        result.diagnostics().findAll { it.code() == Diagnostic.UNUSED_ASYNC_RESOLVER_FIELD }*.optionName() == ['asyncResolverFields.0', 'asyncResolverFields.1']
    }

    def "the string form of the options round-trips"() {
        given:
        def options = base().resolverReturnType('reactor.core.publisher.Mono').environmentParameter(true).throwsException(true)
                .optionalForNullable(true).dataFetcherResultFields(['Query.book', 'Query.books[]']).build()
        def withAsync = base().asyncResolverFields(['@slow', 'Book']).build()

        expect:
        Options.fromMap(options.toMap()).options() == options
        Options.fromMap(withAsync.toMap()).options() == withAsync
        base().build().toMap().keySet().every { !it.contains('Return') && !it.contains('environment') }
    }

    def "the output is identical for every order of the schema files"() {
        given:
        def files = [write('a.graphqls', SCHEMA), write('b.graphqls', 'extend type Query { later(id: ID!): String }\n')]

        expect:
        io.micronaut.graphql.tools.codegen.golden.Determinism.assertDeterministic(files) { order -> GraphQLCodeGenerator.builder().withSchemaFiles(*order)
                .withOutputDirectory(dir.resolve('out')).withOptions(base().resolverReturnType('COMPLETION_STAGE').optionalForNullable(true).build())
                .build().generate().files() }
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example')
    }

    private static String shelf(String wrap, boolean environment, boolean throwing, String mode = '') {
        def wrapped = { String type -> wrap ? String.format(wrap, type) : type }
        def parameters = { List<String> list -> (list + (environment ? ['graphql.schema.DataFetchingEnvironment environment'] : [])).join(', ') }
        def nullable = { String type -> mode == 'optional' ? 'java.util.Optional<' + type + '>' : type }
        boolean result = mode == 'result'
        String clause = throwing ? ' throws Exception' : ''
        String book = 'com.example.model.Book'
        String review = 'com.example.model.Review'
        String version = wrap ? 'Integer' : 'int'
        String books = result ? 'java.util.List<graphql.execution.DataFetcherResult<' + book + '>>' : 'java.util.List<' + book + '>'
        String reviews = result ? 'java.util.List<graphql.execution.DataFetcherResult<' + review + '>>' : 'java.util.List<' + review + '>'
        String bookResult = result ? 'graphql.execution.DataFetcherResult<' + book + '>' : nullable(book)
        return """package com.example.service;

import com.example.resolver.*;
import jakarta.inject.Singleton;

@Singleton
public class Shelf implements BookQueryResolver, BooksQueryResolver, VersionQueryResolver, NoteQueryResolver, TicksSubscriptionResolver, BookResolver {

    @Override public ${wrapped(bookResult)} book(${parameters(['String id'])})${clause} { return null; }
    @Override public ${wrapped(books)} books(${parameters(['Integer first'])})${clause} { return null; }
    @Override public ${wrapped(version)} version(${parameters([])})${clause} { return ${wrap ? 'null' : '0'}; }
    @Override public ${wrapped(nullable('String'))} note(${parameters([])})${clause} { return null; }
    @Override public org.reactivestreams.Publisher<Integer> ticks(${parameters([])})${clause} { return null; }
    @Override public ${wrapped(reviews)} reviews(${parameters([book + ' source', 'Integer first'])})${clause} { return null; }
    @Override public ${wrapped(nullable('java.util.List<String>'))} editors(${parameters([book + ' source', 'Integer first'])})${clause} { return null; }
    @Override public ${wrapped(nullable('Integer'))} rating(${parameters([book + ' source', 'int scale'])})${clause} { return null; }
}
"""
    }

    static final String MODELS = '''package com.example.service;

import com.example.model.Book;
import com.example.model.Review;
import io.micronaut.graphql.tools.annotation.GraphQLModels;

@GraphQLModels(classes = {Book.class, Review.class})
public class Models {
}
'''

    private static String executableShelf() {
        '''package com.example.service;

import com.example.model.*;
import com.example.resolver.*;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

@Singleton
public class Shelf implements BookQueryResolver, BooksQueryResolver, VersionQueryResolver, NoteQueryResolver, BookResolver {

    @Override public CompletionStage<DataFetcherResult<Optional<Book>>> book(String id, DataFetchingEnvironment environment) throws Exception {
        Book book = new Book("1", "T" + id);
        return CompletableFuture.completedFuture(DataFetcherResult.<Optional<Book>>newResult().data(Optional.of(book)).build());
    }
    @Override public CompletionStage<List<DataFetcherResult<Book>>> books(Integer first, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(List.of(DataFetcherResult.<Book>newResult().data(new Book("1", "A")).build(),
                DataFetcherResult.<Book>newResult().data(new Book("2", "B")).build()));
    }
    @Override public CompletionStage<Integer> version(DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(7);
    }
    @Override public CompletionStage<Optional<String>> note(DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(Optional.empty());
    }
    @Override public CompletionStage<DataFetcherResult<List<Review>>> reviews(Book source, Integer first, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(DataFetcherResult.<List<Review>>newResult().data(List.of(new Review(5))).build());
    }
    @Override public CompletionStage<Optional<List<String>>> editors(Book source, Integer first, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(Optional.of(List.of("e")));
    }
    @Override public CompletionStage<Optional<Integer>> rating(Book source, int scale, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(Optional.of(scale * 2));
    }
}
'''
    }

    private static String combinedShelf() {
        '''package com.example.service;

import com.example.model.*;
import com.example.resolver.*;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import jakarta.inject.Singleton;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.reactivestreams.Publisher;

@Singleton
public class Shelf implements BookQueryResolver, BooksQueryResolver, VersionQueryResolver, NoteQueryResolver, TicksSubscriptionResolver, BookResolver {

    @Override public CompletionStage<DataFetcherResult<Optional<Book>>> book(String id, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(DataFetcherResult.<Optional<Book>>newResult().data(Optional.empty()).build());
    }
    @Override public CompletionStage<List<DataFetcherResult<Book>>> books(Integer first, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(List.of());
    }
    @Override public CompletionStage<Integer> version(DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(1);
    }
    @Override public CompletionStage<Optional<String>> note(DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(Optional.empty());
    }
    @Override public Publisher<Integer> ticks(DataFetchingEnvironment environment) throws Exception { return null; }
    @Override public CompletionStage<DataFetcherResult<List<Review>>> reviews(Book source, Integer first, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(DataFetcherResult.<List<Review>>newResult().data(List.of()).build());
    }
    @Override public CompletionStage<Optional<List<String>>> editors(Book source, Integer first, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(Optional.empty());
    }
    @Override public CompletionStage<Optional<Integer>> rating(Book source, int scale, DataFetchingEnvironment environment) throws Exception {
        return CompletableFuture.completedFuture(Optional.empty());
    }
}
'''
    }

    private List<GeneratedFile> generate(Options options) {
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(write('schema.graphqls', SCHEMA)).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.empty: result.diagnostics().toString()
        result.files()
    }

    private Path write(String name, String text) {
        Files.writeString(dir.resolve(name), text)
    }
}
