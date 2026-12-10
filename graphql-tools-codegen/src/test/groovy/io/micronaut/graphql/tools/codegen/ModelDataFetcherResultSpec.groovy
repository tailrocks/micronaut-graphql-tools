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
import io.micronaut.graphql.tools.codegen.golden.GroovyInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import io.micronaut.graphql.tools.codegen.golden.KotlinBatch
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path

/**
 * {@code dataFetcherResultFields} on the properties of generated object types, for every language and model style.
 */
class ModelDataFetcherResultSpec extends Specification {

    @TempDir Path dir

    /** The Kotlin rows of the spec, compiled by one kotlinc call; each case has a package of its own. */
    static final KotlinBatch KOTLIN = new KotlinBatch()
            .add('kotlin') { batchFiles('k1', null) }
            .add('kotlin-bean') { batchFiles('k2', ModelStyle.BEAN) }

    private static List<GeneratedFile> batchFiles(String packageSuffix, ModelStyle style) {
        def options = Options.builder().packageName('com.example.' + packageSuffix).typeMappings([Instant: 'java.time.Instant'])
                .dataFetcherResultFields(ENTRIES).language(Language.KOTLIN)
        KotlinBatch.generate(SCHEMA, (style == null ? options : options.modelStyle(style)).build())
    }

    static final String SCHEMA = '''scalar Instant

interface Node {
  id: ID!
}

type Book implements Node {
  id: ID!
  title: String!
  year: Int!
  subtitle: String
  added: Instant
  reviews: [Review!]!
  notes: [String]
  summary(first: Int): String
}

type Review {
  stars: Int!
}

type Query {
  book: Book
}

type Subscription {
  ticks: Int!
}
'''

    static final List<String> ENTRIES = ['Book.reviews[]', 'Book.notes[]', 'Book.title', 'Book.year', 'Book.subtitle', 'Book.added']

    @Unroll
    def "#name matches the golden snapshot and compiles"() {
        given:
        def files = generate(options)

        expect:
        new GoldenFiles().assertMatches('model-data-fetcher-result-' + name, files.findAll { it.path().contains('/model/') })
        compiler.call(files)

        where:
        name            | options                                                                 | compiler
        'record'        | base().build()                                                          | { new JavaInMemoryCompiler().assertCompiles(it); true }
        'bean'          | base().modelStyle(ModelStyle.BEAN).build()                              | { new JavaInMemoryCompiler().assertCompiles(it); true }
        'kotlin'        | base().language(Language.KOTLIN).build()                                | { KOTLIN.assertCompiles('kotlin'); true }
        'kotlin-bean'   | base().language(Language.KOTLIN).modelStyle(ModelStyle.BEAN).build()    | { KOTLIN.assertCompiles('kotlin-bean'); true }
        'groovy'        | base().language(Language.GROOVY).build()                                | { new GroovyInMemoryCompiler().assertCompiles(it); true }
    }

    def "the record components carry the wrappers"() {
        given:
        def book = new JavaInMemoryCompiler().load(generate(base().build())).loadClass('com.example.model.Book')
        def types = book.recordComponents.collectEntries { [(it.name): it.genericType.typeName] }

        expect:
        types.reviews == 'java.util.List<graphql.execution.DataFetcherResult<com.example.model.Review>>'
        types.notes == 'java.util.List<graphql.execution.DataFetcherResult<java.lang.String>>'
        types.title == 'graphql.execution.DataFetcherResult<java.lang.String>'
        types.year == 'graphql.execution.DataFetcherResult<java.lang.Integer>'
        types.added == 'graphql.execution.DataFetcherResult<java.time.Instant>'
        types.id == 'java.lang.String'
    }

    def "a supported use does not warn and a mapped field is accepted"() {
        when:
        def result = run(base().dataFetcherResultFields(['Book.added[]', 'Book.reviews[]']).typeMappings([Instant: 'java.time.Instant']).build())

        then:
        result.diagnostics().findAll { it.code() == Diagnostic.UNUSED_DATA_FETCHER_RESULT_FIELD }.isEmpty()
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }*.optionName() == ['dataFetcherResultFields.0']

        when:
        def mapped = run(base().dataFetcherResultFields(['Book.added']).typeMappings([Instant: 'java.time.Instant', 'Book.added': 'java.time.OffsetDateTime']).build())

        then:
        mapped.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        mapped.files().find { it.path().endsWith('Book.java') }.content().contains('DataFetcherResult<@Nullable OffsetDateTime> added')
    }

    @Unroll
    def "an entry on #target is an error that names the supported targets"() {
        when:
        def result = run(base().dataFetcherResultFields([entry]).build())
        def errors = result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }

        then:
        errors*.code() == [Diagnostic.INVALID_OPTION_VALUE]
        errors[0].message().contains('supported targets')

        where:
        target                           | entry
        'a subscription field'           | 'Subscription.ticks'
        'an interface field'             | 'Node.id'
        'a field an interface declares'  | 'Book.id'
    }

    def "an entry that matches no field stays a warning and a list entry on a scalar is an error"() {
        when:
        def result = run(base().dataFetcherResultFields(['Book.nothing', 'Book.title[]']).build())

        then:
        result.diagnostics().findAll { it.code() == Diagnostic.UNUSED_DATA_FETCHER_RESULT_FIELD }*.optionName() == ['dataFetcherResultFields.0']
        result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }*.optionName() == ['dataFetcherResultFields.1']
    }

    def "an entry on a method of a type contract still wraps the method and not the model"() {
        given:
        def files = generate(base().dataFetcherResultFields(['Book.summary']).build())

        expect:
        files.find { it.path().endsWith('model/Book.java') }.content().contains('String summary') == false
        files.find { it.path().endsWith('BookResolver.java') }.content().contains('DataFetcherResult<@Nullable String> summary')
    }

    @Unroll
    def "a field in resolverFields and dataFetcherResultFields leaves the #language model without the property and wraps the contract result"() {
        given:
        def files = generate(base().language(lang).resolverFields(['Book.title']).dataFetcherResultFields(['Book.title']).build())
        def model = files.find { it.path().endsWith('model/Book.' + ext) }.content()
        def contract = files.find { it.path().endsWith('BookResolver.' + ext) }.content()

        expect:
        !(model =~ /\btitle\b/)
        model.contains('year')
        contract.contains(wrapped)

        where:
        language | lang            | ext      | wrapped
        'Java'   | Language.JAVA   | 'java'   | 'DataFetcherResult<String> title(Book source);'
        'Kotlin' | Language.KOTLIN | 'kt'     | 'fun title(source: Book): DataFetcherResult<String>'
        'Groovy' | Language.GROOVY | 'groovy' | 'DataFetcherResult<String> title(Book source);'
    }

    def "a generated model with wrapped properties executes against the engine and keeps each element's error"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), ENGINE_SCHEMA)
        def files = GraphQLCodeGenerator.builder().withSchemaFiles(schemaDir.resolve('schema.graphqls')).withOutputDirectory(dir.resolve('out'))
                .withOptions(Options.builder().packageName('com.example').dataFetcherResultFields(['Book.title', 'Book.reviews[]']).build())
                .build().generate().files()
        def result = ClientCompilation.server(work, files, ['com/example/service/Shelf.java': SHELF, 'com/example/service/Models.java': MODELS], schemaDir)
        assert result.success: result.toString()
        def urls = [result.classes.toUri().toURL()] + System.getProperty('java.class.path').split(File.pathSeparator).collect { new File(it).toURI().toURL() }
        def loader = new URLClassLoader(urls as URL[], ClassLoader.platformClassLoader)
        def contextLoader = Thread.currentThread().contextClassLoader
        Thread.currentThread().contextClassLoader = loader
        def context = loader.loadClass('io.micronaut.context.ApplicationContext').builder().classLoader(loader)
                .properties(['micronaut.graphql.tools.schema.locations': ['file:' + schemaDir.resolve('schema.graphqls')]]).start()

        when:
        def response = context.getBean(loader.loadClass('graphql.GraphQL')).execute('{ book { title reviews { stars } } }').toSpecification()

        then:
        response.data == [book: [title: 'T', reviews: [[stars: 5], [stars: 3]]]]
        response.errors*.message == ['partial']

        cleanup:
        context?.close()
        Thread.currentThread().contextClassLoader = contextLoader
    }

    def "the CLIENT mode rejects the option"() {
        expect:
        Options.builder().packageName('com.example').mode(Mode.CLIENT).dataFetcherResultFields(['Book.title']).build().validate()*.code() ==
                [Diagnostic.INVALID_OPTION_COMBINATION]
    }

    static final String ENGINE_SCHEMA = '''type Book {
  title: String!
  reviews: [Review!]!
}

type Review {
  stars: Int!
}

type Query {
  book: Book
}
'''

    static final String MODELS = '''package com.example.service;

import com.example.model.Book;
import com.example.model.Review;
import io.micronaut.graphql.tools.annotation.GraphQLModels;

@GraphQLModels(classes = {Book.class, Review.class})
public class Models {
}
'''

    static final String SHELF = '''package com.example.service;

import com.example.model.*;
import com.example.resolver.*;
import graphql.GraphqlErrorBuilder;
import graphql.execution.DataFetcherResult;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
public class Shelf implements BookQueryResolver {

    @Override public Book book() {
        return new Book(DataFetcherResult.<String>newResult().data("T").build(), List.of(
                DataFetcherResult.<Review>newResult().data(new Review(5)).build(),
                DataFetcherResult.<Review>newResult().data(new Review(3)).error(GraphqlErrorBuilder.newError().message("partial").build()).build()));
    }
}
'''

    private List<GeneratedFile> generate(Options options) {
        def result = run(options)
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty(): result.diagnostics().toString()
        result.files()
    }

    private GenerationResult run(Options options) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), SCHEMA)
        GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out')).withOptions(options).build().generate()
    }

    private static Options.Builder base() {
        Options.builder().packageName('com.example').typeMappings([Instant: 'java.time.Instant']).dataFetcherResultFields(ENTRIES)
    }
}
