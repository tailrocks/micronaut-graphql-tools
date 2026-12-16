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
package io.micronaut.graphql.tools.codegen.schema

import io.micronaut.graphql.tools.codegen.Diagnostic
import io.micronaut.graphql.tools.codegen.GraphQLCodeGenerator
import io.micronaut.graphql.tools.codegen.Mode
import io.micronaut.graphql.tools.codegen.Options
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * Operation documents of client mode in several roots: a root of the module and one of another project, read in the order of the
 * paths whatever the order of the roots and of the files, with one diagnostic for two operations of one name.
 */
class ClientOperationRootsSpec extends Specification {

    static final String SCHEMA = '''
        type Author { id: ID!  name: String! }
        type Book { id: ID!  title: String!  author: Author! }
        type Query { book(id: ID!): Book  books(limit: Int): [Book!]! }
    '''

    @TempDir
    Path directory

    static Options.Builder client() {
        Options.builder().mode(Mode.CLIENT).packageName('com.example')
    }

    private Path write(String path, String text) {
        def file = directory.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        file
    }

    private IrResult build(Map<String, Path> roots, Options options = client().build()) {
        IrBuilder.fromSources([new SchemaSource('schema.graphqls', SCHEMA)], options, [], OperationInput.directories(roots))
    }

    def "documents of two roots are read in the order of their labelled paths, whatever the order of the roots"() {
        given:
        write('module/ops/ByTitle.graphql', 'query ByTitle { books { title } }')
        write('shared/Authors.graphql', 'query Authors { books { author { name } } }')
        def module = directory.resolve('module/ops')
        def shared = directory.resolve('shared')

        when:
        def forward = build(['ops': module, '../shared': shared])
        def backward = build(['../shared': shared, 'ops': module])

        then:
        forward.diagnostics().empty
        forward.ir().operations()*.names()*.sdlName() == ['Authors', 'ByTitle']
        forward.ir().operations()*.origin()*.path() == ['../shared/Authors.graphql', 'ops/ByTitle.graphql']
        backward.ir() == forward.ir()
    }

    def "the include and exclude globs apply in each root"() {
        given:
        write('a/keep.graphql', 'query Keep { books { title } }')
        write('a/skip.draft.graphql', 'query Skip { books { title } }')
        write('b/other.gql', 'query Other { books { title } }')
        write('b/keep2.graphql', 'query KeepTwo { books { id } }')

        when:
        def result = build(['a': directory.resolve('a'), 'b': directory.resolve('b')],
                client().operationExcludes(['**/*.draft.graphql']).build())

        then:
        result.diagnostics().empty
        result.ir().operations()*.names()*.sdlName() == ['Keep', 'KeepTwo']
    }

    def "a root that selects nothing is no problem while another root selects a document, and all of them selecting nothing is one error"() {
        given:
        write('full/q.graphql', 'query Q { books { id } }')
        write('empty/readme.md', 'nothing')

        expect:
        build(['full': directory.resolve('full'), 'empty': directory.resolve('empty')]).diagnostics().empty
        build(['empty': directory.resolve('empty')]).diagnostics()*.code() == [Diagnostic.NO_OPERATION_DOCUMENTS]
    }

    def "a root that does not exist is an error that names it"() {
        given:
        write('full/q.graphql', 'query Q { books { id } }')

        when:
        def result = build(['full': directory.resolve('full'), 'gone': directory.resolve('gone')])

        then:
        result.diagnostics()*.code() == [Diagnostic.OPERATION_FILE_UNREADABLE]
        result.diagnostics()[0].message().contains('gone')
    }

    def "a file that two roots reach is read once"() {
        given:
        write('ops/nested/q.graphql', 'query Q { books { id } }')

        when:
        def result = build(['outer': directory.resolve('ops'), 'inner': directory.resolve('ops/nested')])

        then:
        result.diagnostics().empty
        result.ir().operations()*.names()*.sdlName() == ['Q']
    }

    def "two operations of one name in two roots are one diagnostic that names both files, #name"() {
        given:
        write('module/ops/A.graphql', first)
        write('shared/A.graphql', second)

        when:
        def result = build(['ops': directory.resolve('module/ops'), '../shared': directory.resolve('shared')])

        then:
        result.hasErrors()
        result.ir().operations().empty
        result.diagnostics().size() == 1
        result.diagnostics()[0].code() == Diagnostic.DUPLICATE_OPERATION
        result.diagnostics()[0].message().contains("'Books' is defined twice")
        result.diagnostics()[0].message().contains('../shared/A.graphql:1:')
        result.diagnostics()[0].message().contains('ops/A.graphql:1:')

        where:
        name                         | first                                                  | second
        'identical documents'        | 'query Books { books { title } }'                      | 'query Books { books { title } }'
        'different selections'       | 'query Books { books { title } }'                      | 'query Books { books { id author { name } } }'
        'different arguments'        | 'query Books($n: Int) { books(limit: $n) { title } }'  | 'query Books { books { title } }'
        'different argument types'   | 'query Books($n: Int) { books(limit: $n) { title } }'  | 'query Books($n: Int!) { books(limit: $n) { title } }'
    }

    def "the generator takes the roots as an alternative to the other forms of operation input"() {
        given:
        write('schema/schema.graphqls', SCHEMA)
        write('ops/q.graphql', 'query Q { books { id } }')
        def builder = { GraphQLCodeGenerator.builder().withSchemaDirectory(directory.resolve('schema')).withOutputDirectory(directory.resolve('out'))
                .withOptions(client().build()) }

        expect:
        builder().withOperationDirectories(['ops': directory.resolve('ops')]).build().toIr().ir().operations()*.names()*.sdlName() == ['Q']

        when:
        builder().withOperationDirectories(['ops': directory.resolve('ops')]).withOperationDirectory(directory.resolve('ops')).build()

        then:
        thrown(IllegalStateException)
    }
}
