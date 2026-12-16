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
package io.micronaut.graphql.tools.maven

import org.apache.maven.plugin.MojoFailureException
import org.apache.maven.plugin.logging.SystemStreamLog
import org.apache.maven.plugin.testing.MojoRule
import org.junit.Rule
import spock.lang.Specification
import spock.lang.TempDir
import spock.lang.Unroll

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.util.stream.Collectors

/**
 * Client mode of the goal: split schema files, include and exclude rules, operation directories outside the project, output that does
 * not depend on the order of files and directories, one diagnostic for two operations of one name, and the incremental run with an
 * edit of one document.
 */
class ClientModeMojoSpec extends Specification {

    static final Map<String, String> SCHEMA = [
            'query.graphqls' : 'type Query { book(id: ID!): Book  books(genre: Genre): [Book!]!  authors: [Author!]! }\n',
            'book.graphqls'  : 'type Book { id: ID!  title: String!  genre: Genre  author: Author! }\nenum Genre { FANTASY HORROR }\n',
            'author.graphqls': 'type Author { id: ID!  name: String! }\nextend type Author { books: [Book!]! }\n']

    static final String GET_BOOK = 'query GetBook($id: ID!) { book(id: $id) { id title author { name } } }\n'
    static final String LIST_BOOKS = 'query ListBooks($genre: Genre) { books(genre: $genre) { id title genre } }\n'
    static final String ALL_AUTHORS = 'query AllAuthors { authors { id name books { title } } }\n'

    static final String OUTPUT = 'target/generated-sources/graphql-tools'
    static final String MODEL = 'java/example/library/model/'

    @Rule
    MojoRule rule = new MojoRule()

    @TempDir
    Path workspace

    Path dir

    private final List<String> errors = []
    private final List<String> infos = []

    def setup() {
        dir = workspace.resolve('app')
        Files.createDirectories(dir)
        SCHEMA.each { name, text -> write("src/main/resources/graphql/$name", text) }
    }

    private void write(String path, String text) {
        def file = dir.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private void writeOutside(String path, String text) {
        def file = workspace.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private MojoProject project(String extra = '', String operationRoots = '<operationDirectory>src/main/graphql</operationDirectory>') {
        def built = MojoProject.create(rule, dir, """<mode>CLIENT</mode>
            <packageName>example.library</packageName>
            <operationDirectories>$operationRoots</operationDirectories>
            $extra""")
        built.mojo.setLog(new SystemStreamLog() {
            @Override
            void info(CharSequence content) {
                infos << content.toString()
            }

            @Override
            void error(CharSequence content) {
                errors << content.toString()
            }
        })
        built
    }

    private Map<String, String> generated() {
        def root = dir.resolve(OUTPUT)
        Files.walk(root).withCloseable { paths -> paths.filter { Files.isRegularFile(it) && !it.fileName.toString().startsWith('.') }.collect(Collectors.toList()) }
                .collectEntries { [(root.relativize(it).toString()): Files.readString(it)] }.sort()
    }

    def "split schema files and documents of two directories, one of them outside the project, generate one package"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        writeOutside('shared/ListBooks.graphql', LIST_BOOKS)
        writeOutside('shared/nested/AllAuthors.graphql', ALL_AUTHORS)

        when:
        project('', "<operationDirectory>src/main/graphql</operationDirectory><operationDirectory>${workspace.resolve('shared')}</operationDirectory>").mojo.execute()
        def files = generated()

        then:
        files.keySet().containsAll(["${MODEL}GetBook.java", "${MODEL}ListBooks.java", "${MODEL}AllAuthors.java", "${MODEL}Genre.java"].collect { it.toString() })
        files["${MODEL}AllAuthorsAuthors.java".toString()].contains('books')
        files.keySet().findAll { it.endsWith('.java') }.every { it.startsWith('java/example/library/') }
        dir.resolve('target/generated-sources/graphql-tools/resources/META-INF/micronaut-graphql-tools/type-mappings.properties').toFile().isFile()
    }

    def "without an operation directory the goal reads the documents from the schema directory"() {
        given:
        write('src/main/resources/graphql/GetBook.graphql', GET_BOOK)

        when:
        MojoProject.create(rule, dir, '<mode>CLIENT</mode><packageName>example.library</packageName>').mojo.execute()

        then:
        generated().keySet().contains("${MODEL}GetBook.java".toString())
    }

    def "include and exclude rules select the schema files and the documents"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        write('src/main/graphql/drafts/Broken.graphql', 'query Broken { nope }\n')
        write('src/main/graphql/Next.wip.graphql', 'query Next { nope }\n')
        write('src/main/graphql/notes.md', 'Not GraphQL\n')
        write('src/main/resources/graphql/internal/Legacy.graphqls', 'type Book { legacy: Boolean }\n')

        when:
        project('''<excludes><exclude>**/internal/**</exclude></excludes>
            <operationIncludes><include>**/*.graphql</include></operationIncludes>
            <operationExcludes><exclude>**/drafts/**</exclude><exclude>**/*.wip.graphql</exclude></operationExcludes>''').mojo.execute()

        then:
        generated().keySet().contains("${MODEL}GetBook.java".toString())
        !generated().keySet().any { it.contains('Broken') || it.contains('Next') }
    }

    @Unroll
    def "two operations of one name in two directories fail with one diagnostic that names both files, #name"() {
        given:
        write('src/main/graphql/Books.graphql', first)
        writeOutside('shared/Books.graphql', second)

        when:
        project('', "<operationDirectory>src/main/graphql</operationDirectory><operationDirectory>${workspace.resolve('shared')}</operationDirectory>").mojo.execute()

        then:
        thrown(MojoFailureException)
        errors.findAll { it.contains('duplicate-operation') }.size() == 1
        errors.findAll { it.contains('is defined twice') }.size() == 1
        errors.find { it.contains('duplicate-operation') }.contains('src/main/graphql/Books.graphql:1:')
        errors.find { it.contains('duplicate-operation') }.contains('../shared/Books.graphql:1:')
        !Files.exists(dir.resolve(OUTPUT).resolve(GeneratedSources.MANIFEST))

        where:
        name                       | first                                                 | second
        'identical documents'      | 'query Books { books { title } }'                     | 'query Books { books { title } }'
        'different selections'     | 'query Books { books { title } }'                     | 'query Books { books { id author { name } } }'
        'different arguments'      | 'query Books($g: Genre) { books(genre: $g) { title } }' | 'query Books { books { title } }'
    }

    def "the output is the same for any order of files and directories"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        writeOutside('shared/ListBooks.graphql', LIST_BOOKS)
        writeOutside('shared/AllAuthors.graphql', ALL_AUTHORS)
        def both = "<operationDirectory>src/main/graphql</operationDirectory><operationDirectory>${workspace.resolve('shared')}</operationDirectory>"
        project('', both).mojo.execute()
        def expected = generated()

        when: 'the same documents are in other files, in other directories, and the directories are listed the other way round'
        dir.resolve('src/main/graphql/GetBook.graphql').toFile().delete()
        workspace.resolve('shared').toFile().deleteDir()
        write('src/main/other/z.graphql', [ALL_AUTHORS, GET_BOOK].join('\n'))
        writeOutside('elsewhere/a.graphql', LIST_BOOKS)
        project('', "<operationDirectory>${workspace.resolve('elsewhere')}</operationDirectory><operationDirectory>src/main/other</operationDirectory>")
                .mojo.execute()

        then:
        !expected.isEmpty()
        generated() == expected
    }

    def "a changed document regenerates, and only the files of its operation are written"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        writeOutside('shared/ListBooks.graphql', LIST_BOOKS)
        def roots = "<operationDirectory>src/main/graphql</operationDirectory><operationDirectory>${workspace.resolve('shared')}</operationDirectory>"
        project('', roots).mojo.execute()
        def before = generated()
        // a file that the next run rewrites gets a newer time than this one, whatever the resolution of the file system
        def past = FileTime.from(Instant.parse('2020-01-01T00:00:00Z'))
        ['GetBook', 'GetBookBook', 'GetBookVariables', 'Genre'].each {
            Files.setLastModifiedTime(dir.resolve(OUTPUT).resolve("${MODEL}${it}.java"), past)
        }
        def stamps = ['GetBook', 'GetBookBook', 'GetBookVariables', 'Genre'].collectEntries {
            [(it): Files.getLastModifiedTime(dir.resolve(OUTPUT).resolve("${MODEL}${it}.java"))]
        }
        infos.clear()

        when: 'nothing changed, then a document of the outside directory does'
        project('', roots).mojo.execute()
        def skipped = infos.any { it.contains('up to date') }
        writeOutside('shared/ListBooks.graphql', 'query ListBooks($genre: Genre) { books(genre: $genre) { id } }\n')
        infos.clear()
        project('', roots).mojo.execute()
        def after = generated()

        then:
        skipped
        !infos.any { it.contains('up to date') }
        (before.keySet() + after.keySet()).findAll { before[it] != after[it] }.every { it.startsWith("${MODEL}ListBooks".toString()) }
        after["${MODEL}ListBooks.java".toString()] != before["${MODEL}ListBooks.java".toString()] ||
                after["${MODEL}ListBooksBooks.java".toString()] != before["${MODEL}ListBooksBooks.java".toString()]
        stamps.every { name, time -> Files.getLastModifiedTime(dir.resolve(OUTPUT).resolve("${MODEL}${name}.java")) == time }
    }

    def "a moved operation directory regenerates, and a removed operation leaves no stale source"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        write('src/main/graphql/ListBooks.graphql', LIST_BOOKS)
        project().mojo.execute()
        assert generated().keySet().contains("${MODEL}ListBooks.java".toString())

        when:
        dir.resolve('src/main/graphql/ListBooks.graphql').toFile().delete()
        project().mojo.execute()

        then:
        !generated().keySet().any { it.contains('ListBooks') }
        generated().keySet().contains("${MODEL}GetBook.java".toString())
    }

    def "publishTypeMappings off writes no mappings file and adds no resource root"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        def withMappings = project()
        def without = project('<publishTypeMappings>false</publishTypeMappings>')

        when:
        without.mojo.execute()

        then:
        !Files.exists(dir.resolve('target/generated-sources/graphql-tools/resources/META-INF/micronaut-graphql-tools/type-mappings.properties'))
        !without.project.resources.any { it.directory.endsWith('resources') && it.directory.contains('graphql-tools') }
        withMappings.mojo.@publishTypeMappings
        !without.mojo.@publishTypeMappings
    }

    def "switching publishTypeMappings regenerates, so the mappings file follows the setting"() {
        given:
        write('src/main/graphql/ListBooks.graphql', LIST_BOOKS)
        def mappings = dir.resolve('target/generated-sources/graphql-tools/resources/META-INF/micronaut-graphql-tools/type-mappings.properties')
        project('<publishTypeMappings>false</publishTypeMappings>').mojo.execute()
        assert !Files.exists(mappings)

        when:
        project().mojo.execute()

        then:
        Files.exists(mappings)

        when:
        project('<publishTypeMappings>false</publishTypeMappings>').mojo.execute()

        then:
        !Files.exists(mappings)
    }

    def "a root that does not exist fails the goal even when the other roots are unchanged since a successful run"() {
        given:
        write('src/main/graphql/GetBook.graphql', GET_BOOK)
        project().mojo.execute()

        when:
        project('', "<operationDirectory>src/main/graphql</operationDirectory><operationDirectory>${workspace.resolve('gone')}</operationDirectory>")
                .mojo.execute()

        then:
        thrown(MojoFailureException)
        errors.any { it.contains('operation-file-unreadable') && it.contains('gone') }
    }

    def "server mode does not read the operation directories"() {
        given:
        write('src/main/graphql/Broken.graphql', 'query Broken { nope }\n')

        when:
        MojoProject.create(rule, dir, '''<packageName>example.library</packageName>
            <operationDirectories><operationDirectory>src/main/graphql</operationDirectory></operationDirectories>''').mojo.execute()

        then:
        noExceptionThrown()
        generated().keySet().contains('java/example/library/model/Genre.java')
    }
}
