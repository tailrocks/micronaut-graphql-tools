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
import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path

class CompatibilitySpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''interface Node {
  id: ID!
}

"A book."
type Book implements Node {
  id: ID!
  title: String!
  subtitle: String
  pages: Int!
  reviews(first: Int): [Review!]!
}

type Review {
  stars: Int!
}

type Query {
  book(id: ID!): Book
  books: [Book!]!
}

type Mutation {
  addBook(title: String!): Book!
}
'''

    def "the preset output matches the golden snapshot and compiles"() {
        given:
        def files = generate(preset().build())

        expect:
        new GoldenFiles().assertMatches('compatibility-third-party', files)
        new JavaInMemoryCompiler().assertCompiles(files)
    }

    def "the preset sets the four options and nothing else"() {
        given:
        def options = preset().build()
        def defaults = base().build()

        expect:
        options.modelStyle() == ModelStyle.BEAN
        // the preset leaves the accessors of an open interface to the default, which follows its model style
        options.interfaceAccessors() == InterfaceAccessors.FOLLOW_MODEL_STYLE
        options.resolverReturnType() == 'COMPLETION_STAGE'
        options.environmentParameter()
        options.throwsException()
        options.toBuilder().compatibility(Compatibility.NONE).modelStyle(ModelStyle.RECORD).resolverReturnType('PLAIN')
                .environmentParameter(false).throwsException(false).build() == defaults
    }

    def "an option that is set explicitly overrides the preset, in any order"() {
        expect:
        def built = options.build()
        [built.modelStyle(), built.resolverReturnType(), built.environmentParameter(), built.throwsException()] == expected

        where:
        [options, expected] << [
                [preset().modelStyle(ModelStyle.RECORD), [ModelStyle.RECORD, 'COMPLETION_STAGE', true, true]],
                [preset().resolverReturnType('PLAIN'), [ModelStyle.BEAN, 'PLAIN', true, true]],
                [preset().resolverReturnType('reactor.core.publisher.Mono'), [ModelStyle.BEAN, 'reactor.core.publisher.Mono', true, true]],
                [preset().environmentParameter(false), [ModelStyle.BEAN, 'COMPLETION_STAGE', false, true]],
                [preset().throwsException(false), [ModelStyle.BEAN, 'COMPLETION_STAGE', true, false]],
                [preset().modelStyle(ModelStyle.RECORD).resolverReturnType('PLAIN').environmentParameter(false).throwsException(false),
                 [ModelStyle.RECORD, 'PLAIN', false, false]]
        ]
    }

    def "an explicit option wins when it is set before the preset"() {
        when:
        def options = Options.builder().packageName('com.example').environmentParameter(false).throwsException(false)
                .modelStyle(ModelStyle.RECORD).resolverReturnType('PLAIN').compatibility(Compatibility.THIRD_PARTY_CODEGEN).build()

        then:
        options == base().build().toBuilder().compatibility(Compatibility.THIRD_PARTY_CODEGEN).build()
    }

    def "an explicit option overrides the preset in the generated code"() {
        given:
        def files = generate(preset().modelStyle(ModelStyle.RECORD).environmentParameter(false).throwsException(false).build())
        def book = files.find { it.path() == 'com/example/model/Book.java' }.content()
        def contract = files.find { it.path() == 'com/example/resolver/BookQueryResolver.java' }.content()

        expect:
        book.contains('public record Book(')
        contract.contains('CompletionStage<@Nullable Book> book(String id);')
    }

    def "the string form of #name round-trips"() {
        expect:
        Options.fromMap(options.toMap()).options() == options
        Options.fromMap(options.toMap()).diagnostics().empty

        where:
        name                     | options
        'the preset'             | preset().build()
        'the preset with a style' | preset().modelStyle(ModelStyle.RECORD).build()
        'the preset with all four set to their defaults' | preset().modelStyle(ModelStyle.RECORD).resolverReturnType('PLAIN')
                .environmentParameter(false).throwsException(false).build()
        'the preset with a class'  | preset().resolverReturnType('reactor.core.publisher.Mono').throwsException(false).build()
    }

    def "the string form of the preset lists only the compatibility, and an override"() {
        expect:
        preset().build().toMap() == [compatibility: 'THIRD_PARTY_CODEGEN', packageName: 'com.example']
        preset().environmentParameter(false).build().toMap() == [compatibility: 'THIRD_PARTY_CODEGEN', environmentParameter: 'false',
                                                                  packageName: 'com.example']
        base().build().toMap() == [packageName: 'com.example']
    }

    def "the preset is read from its string form, and an explicit value wins"() {
        when:
        def result = Options.fromMap([packageName: 'com.example', compatibility: 'THIRD_PARTY_CODEGEN', throwsException: 'false'])

        then:
        result.diagnostics().empty
        result.options() == preset().throwsException(false).build()
    }

    def "an unknown preset is a diagnostic that lists the constants"() {
        when:
        def result = Options.fromMap([packageName: 'com.example', compatibility: 'OTHER'])

        then:
        result.diagnostics()*.optionName() == ['compatibility']
        result.diagnostics()[0].message().contains('THIRD_PARTY_CODEGEN')
    }

    def "the preset needs mode SERVER"() {
        when:
        def diagnostics = preset().mode(Mode.CLIENT).build().validate()

        then:
        diagnostics*.optionName() == ['compatibility']
        diagnostics[0].code() == Diagnostic.INVALID_OPTION_COMBINATION
    }

    def "the preset output has mutable beans with the accessors of a bean and no property for a resolver field"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(preset().build()))
        def book = loader.loadClass('com.example.model.Book')
        def node = loader.loadClass('com.example.model.Node')

        expect:
        !book.isRecord()
        Modifier.isPublic(book.modifiers) && Modifier.isFinal(book.modifiers)
        book.isAnnotationPresent(Introspected)
        node.isAssignableFrom(book)
        book.declaredFields*.name == ['id', 'title', 'subtitle', 'pages']
        book.declaredMethods*.name.findAll { it.startsWith('get') || it.startsWith('set') }.sort() ==
                ['getId', 'getPages', 'getSubtitle', 'getTitle', 'setId', 'setPages', 'setSubtitle', 'setTitle']
        book.getMethod('setPages', int).returnType == void
        book.getMethod('getPages').returnType == int
        node.getMethod('getId').returnType == String
        node.declaredMethods*.name == ['getId']
    }

    def "a bean compares by value and prints its properties"() {
        given:
        def loader = new JavaInMemoryCompiler().load(generate(preset().build()))
        def make = { String title ->
            def book = loader.loadClass('com.example.model.Book').getConstructor().newInstance()
            book.setId('1')
            book.setTitle(title)
            book.setPages(3)
            book
        }

        expect:
        make('A') == make('A')
        make('A') != make('B')
        make('A').hashCode() == make('A').hashCode()
        make('A').toString() == 'Book{id=1, title=A, subtitle=null, pages=3}'
    }

    def "hand-written implementations in the style of a third-party generator compile against the preset output in strict mode"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def result = ClientCompilation.server(work, generate(preset().build()),
                ['com/example/service/Shelf.java': SHELF, 'com/example/service/Models.java': MODELS], schemaDir)

        expect:
        result.errors.empty
        result.success
    }

    def "a hand-written implementation that expects plain returns does not compile against the preset"() {
        given:
        def work = Files.createDirectories(dir.resolve('work'))
        def schemaDir = Files.createDirectories(dir.resolve('schema'))
        Files.writeString(schemaDir.resolve('schema.graphqls'), SCHEMA)
        def result = ClientCompilation.server(work, generate(preset().build()),
                ['com/example/service/Shelf.java': SHELF.replace('CompletionStage<List<Book>> books(DataFetchingEnvironment environment) throws Exception',
                        'List<Book> books()')], schemaDir)

        expect:
        !result.success
    }

    static final String SHELF = CompatibilitySpec.getResourceAsStream('/third-party-callers/Shelf.java').text

    static final String MODELS = '''package com.example.service;

import com.example.model.Book;
import com.example.model.Review;
import io.micronaut.graphql.tools.annotation.GraphQLModels;

@GraphQLModels(classes = {Book.class, Review.class})
public class Models {
}
'''

    private static Options.Builder base() {
        Options.builder().packageName('com.example')
    }

    private static Options.Builder preset() {
        base().compatibility(Compatibility.THIRD_PARTY_CODEGEN)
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
