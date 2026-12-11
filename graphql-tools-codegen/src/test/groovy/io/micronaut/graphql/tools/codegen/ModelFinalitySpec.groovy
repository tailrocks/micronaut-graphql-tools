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

import io.micronaut.graphql.tools.codegen.golden.JavaInMemoryCompiler
import spock.lang.Specification
import spock.lang.TempDir

import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path

class ModelFinalitySpec extends Specification {

    @TempDir Path dir

    static final String SCHEMA = '''union SearchResult = Book | Folder

type Book {
  id: ID!
  title: String!
}

type Folder {
  id: ID!
}

type Query {
  books: [Book!]!
}
'''

    def "the default FINAL keeps a final bean and the instanceof form of equals"() {
        given:
        def book = content(Options.builder().packageName('com.example').modelStyle(ModelStyle.BEAN).build(), 'Book.java')

        expect:
        book.contains('public final class Book')
        book.contains('instanceof Book')
        !book.contains('getClass()')
        Options.builder().build().modelFinality() == ModelFinality.FINAL
    }

    def "OPEN writes a plain class, keeps the getters final, compares with getClass and a subclass compiles"() {
        given:
        def files = generate(open(SealedAbstractTypes.NEVER))
        def book = files.find { it.path() == 'com/example/model/Book.java' }.content()
        def view = new GeneratedFile('com/example/model/BookView.java',
                'package com.example.model;\npublic class BookView extends Book { }\n')
        def loader = new JavaInMemoryCompiler().load(files + [view])
        def base = loader.loadClass('com.example.model.Book').getDeclaredConstructor().newInstance()
        def sub = loader.loadClass('com.example.model.BookView').getDeclaredConstructor().newInstance()

        expect:
        book.contains('public class Book')
        !book.contains('final class')
        book.contains('public final String getTitle()')
        book.contains('getClass()')
        !book.contains('instanceof')
        !Modifier.isFinal(loader.loadClass('com.example.model.Book').modifiers)
        base != sub
        base == loader.loadClass('com.example.model.Book').getDeclaredConstructor().newInstance()
    }

    def "OPEN under sealedAbstractTypes AUTO writes non-sealed for a permitted member and compiles, and NEVER adds none"() {
        given:
        def auto = generate(open(SealedAbstractTypes.AUTO))
        def never = generate(open(SealedAbstractTypes.NEVER))

        expect:
        auto.find { it.path() == 'com/example/model/Book.java' }.content().contains('public non-sealed class Book')
        auto.find { it.path() == 'com/example/model/Folder.java' }.content().contains('public non-sealed class Folder')
        !never.any { it.content().contains('non-sealed') }
        new JavaInMemoryCompiler().assertCompiles(auto)
        new JavaInMemoryCompiler().assertCompiles(never)
    }

    def "OPEN with FINAL-only styles and languages is an options error"() {
        given:
        def groovy = Options.builder().packageName('com.example').language(Language.GROOVY).modelStyle(ModelStyle.BEAN)
                .modelFinality(ModelFinality.OPEN).build()
        def record = Options.builder().packageName('com.example').modelFinality(ModelFinality.OPEN).build()
        def client = Options.builder().packageName('com.example').mode(Mode.CLIENT).modelFinality(ModelFinality.OPEN).build()

        expect:
        [groovy, record, client].every {
            def found = OptionsValidator.validate(it)
            found.any { d -> d.code() == Diagnostic.INVALID_OPTION_COMBINATION && d.message().contains('modelFinality') }
        }
    }

    def "OPEN round-trips through the option map and FINAL is not written"() {
        given:
        def opened = Options.builder().modelStyle(ModelStyle.BEAN).modelFinality(ModelFinality.OPEN).build()

        expect:
        OptionsForm.toMap(opened).modelFinality == 'OPEN'
        !OptionsForm.toMap(Options.builder().build()).containsKey('modelFinality')
        OptionsForm.fromMap(OptionsForm.toMap(opened)).options().modelFinality() == ModelFinality.OPEN
    }

    private static Options open(SealedAbstractTypes sealing) {
        Options.builder().packageName('com.example').modelStyle(ModelStyle.BEAN).modelFinality(ModelFinality.OPEN)
                .sealedAbstractTypes(sealing).build()
    }

    private String content(Options options, String name) {
        generate(options).find { it.path().endsWith('/' + name) }.content()
    }

    private List<GeneratedFile> generate(Options options) {
        Path file = Files.writeString(dir.resolve('schema.graphqls'), SCHEMA)
        def result = GraphQLCodeGenerator.builder().withSchemaFiles(file).withOutputDirectory(dir.resolve('out'))
                .withOptions(options).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files()
    }
}
