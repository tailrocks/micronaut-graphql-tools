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
package io.micronaut.graphql.tools.binding

import io.micronaut.graphql.tools.binding.internal.client.ClientDirectories
import io.micronaut.graphql.tools.binding.internal.client.ClientOperations
import io.micronaut.graphql.tools.binding.internal.client.ClientOutcome
import io.micronaut.graphql.tools.binding.internal.client.ClientRequest
import io.micronaut.graphql.tools.binding.internal.client.ClientRules
import io.micronaut.graphql.tools.binding.internal.client.ClientSchemaBuilder
import io.micronaut.graphql.tools.binding.internal.client.PayloadMode
import io.micronaut.graphql.tools.binding.internal.finding.FindingRenderer
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/**
 * The rules of the client: the layout of the client directories, the selection of an operation, the assembly of the operation
 * with the fragments it uses, the validation against the client schema and the diagnostics. A test asserts the codes and the
 * locations, never the message of graphql-java.
 */
class ClientOperationsSpec extends Specification {

    static final String SCHEMA = '''\
type Query {
  book(id: ID!): Book
  books(genre: String): [Book!]!
  search(term: String!): [SearchResult!]!
  version: String
}
type Mutation {
  save(title: String!): Book
}
type Book {
  id: ID!
  title: String
  author: String
}
type Magazine {
  id: ID!
  issue: Int
}
union SearchResult = Book | Magazine
'''

    @TempDir
    Path work

    Path clients
    Path server

    def setup() {
        clients = Files.createDirectories(work.resolve('client'))
        server = Files.createDirectories(work.resolve('server-schema'))
    }

    private Path schemaDir(String name, String sdl = SCHEMA) {
        Path dir = Files.createDirectories(clients.resolve(name))
        Files.writeString(dir.resolve('schema.graphqls'), sdl)
        return dir
    }

    private static void write(Path dir, String file, String text) {
        Path path = dir.resolve(file)
        Files.createDirectories(path.parent)
        Files.writeString(path, text)
    }

    private ClientOperations operations(boolean checks = true, long stack = ClientSchemaBuilder.STACK_BYTES) {
        return new ClientOperations(new ClientDirectories([clients], [server]), checks, stack)
    }

    private static ClientRequest request(String value, String name = '', String schema = 'books', String method = 'book') {
        return new ClientRequest("example.BookClient#${method}()".toString(), method, schema, value, name)
    }

    // the printer of graphql-java spaces a compact document a little differently from one release to the next, the content does not change
    private static String text(ClientOutcome outcome) {
        return outcome.operation().document().replaceAll(/\s+/, '')
    }

    private static String text(String document) {
        return document.replaceAll(/\s+/, '')
    }

    private static List<String> codes(ClientOutcome outcome) {
        return outcome.findings()*.code()
    }

    void "an inline operation is assembled, validated and described"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(request('query Book($id: ID!) { book(id: $id) { title } }'))

        then:
        outcome.findings().isEmpty()
        text(outcome) == text('query Book($id: ID!) {book(id: $id) {title}}')
        outcome.operation().operationName() == 'Book'
        outcome.operation().operationType() == 'query'
        outcome.operation().variables() == ['id']
        outcome.operation().payload() == PayloadMode.FIELD
    }

    void "the shorthand query is an anonymous query, and several root fields make the payload the data object"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(request('{ version books { id } }'))

        then:
        outcome.operation().operationName() == ''
        outcome.operation().operationType() == 'query'
        outcome.operation().variables() == []
        outcome.operation().payload() == PayloadMode.DATA
    }

    void "a mutation and a subscription keep their type"() {
        given:
        schemaDir('books')

        expect:
        operations().resolve(request('mutation Save($t: String!) { save(title: $t) { id } }')).operation().operationType() == 'mutation'
    }

    void "an alias counts as the response key, so two aliases of one field are two root fields"() {
        given:
        schemaDir('books')

        when:
        def one = operations().resolve(request('{ a: version }')).operation()
        def two = operations().resolve(request('{ a: version b: version }')).operation()

        then:
        one.payload() == PayloadMode.FIELD
        two.payload() == PayloadMode.DATA
    }

    void "root fields reached through a fragment spread and an inline fragment are counted"() {
        given:
        schemaDir('books')

        when:
        def one = operations().resolve(request('{ ...Root } fragment Root on Query { ... on Query { version } }')).operation()
        def two = operations().resolve(request('{ ...Root version } fragment Root on Query { books { id } }')).operation()

        then:
        one.payload() == PayloadMode.FIELD
        two.payload() == PayloadMode.DATA
    }

    void "the used fragments of the document are part of the assembled document, the unused ones are not"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(request('''
            query Books { books { ...Titled } }
            fragment Titled on Book { title ...Authored }
            fragment Authored on Book { author }
            fragment Unused on Book { id }
            query Other { version }'''.stripIndent(), 'Books'))

        then:
        outcome.findings().isEmpty()
        text(outcome) == text('query Books {books {...Titled}} fragment Authored on Book {author} fragment Titled on Book {title ...Authored}')
    }

    void "the fragments of the client directory complete an inline document, and the document wins over the directory"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'fragments/book.graphql', 'fragment Titled on Book { title }\nfragment Authored on Book { author }')

        when:
        def outcome = operations().resolve(request('query { books { ...Titled ...Authored } } fragment Titled on Book { id }'))

        then:
        outcome.findings().isEmpty()
        text(outcome) == text('{books {...Titled ...Authored}} fragment Authored on Book {author} fragment Titled on Book {id}')
    }

    void "a fragment that nothing defines is a client-document-invalid at its position, also with the checks off"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations(checks).resolve(request('{ books {\n  ...Missing } }'))

        then:
        codes(outcome) == ['client-document-invalid']
        outcome.findings()[0].documentLocation().path() == null
        outcome.findings()[0].documentLocation().line() == 2
        outcome.findings()[0].documentLocation().column() == 3

        where:
        checks << [true, false]
    }

    void "an operation is selected by name from a file of the client directory, by the value or by the method name"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'ops/book.graphql', 'query FindBook($id: ID!) { book(id: $id) { ...Titled } }\nfragment Titled on Book { title }')

        when:
        def byValue = operations().resolve(request('FindBook'))
        def byMethod = operations().resolve(request('', '', 'books', 'FindBook'))
        def byName = operations().resolve(request('', 'FindBook'))

        then:
        [byValue, byMethod, byName].every { it.findings().isEmpty() }
        [byValue, byMethod, byName].collect { text(it) }.toSet() ==
                [text('query FindBook($id: ID!) {book(id: $id) {...Titled}} fragment Titled on Book {title}')].toSet()
        byValue.operation().variables() == ['id']
    }

    void "a name that no file defines is client-operation-not-found"() {
        given:
        schemaDir('books')

        expect:
        codes(operations().resolve(request('Nothing'))) == ['client-operation-not-found']
        codes(operations().resolve(request('', '', 'books', 'nothing'))) == ['client-operation-not-found']
    }

    void "a name that two files define is client-operation-ambiguous"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'a.graphql', 'query Same { version }')
        write(dir, 'b.graphql', 'query Same { version }')

        expect:
        codes(operations().resolve(request('Same'))) == ['client-document-invalid', 'client-operation-ambiguous']
    }

    void "an operation name that two files define is client-document-invalid, reported once, even when no method selects it"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'a.graphql', 'query Find { version }')
        write(dir, 'b.graphql', 'mutation Find { save(title: "t") { id } }')
        write(dir, 'c.graphql', 'query Other { version }')

        when:
        def outcome = operations(checks).resolve(request('Other'))

        then:
        codes(outcome) == ['client-document-invalid']
        outcome.findings()[0].sentence().contains('Find')

        where:
        checks << [true, false]
    }

    void "two identical copies of one operation name are client-document-invalid too"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'a.graphql', 'query Same { version }')
        write(dir, 'b.graphql', 'query Same { version }')
        write(dir, 'c.graphql', 'query Other { version }')

        expect:
        codes(operations().resolve(request('Other'))) == ['client-document-invalid']
    }

    void "an operation name that three files define reports the count and the files, at the second definition"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'a.graphql', 'query Find { version }')
        write(dir, 'b.graphql', 'query Find { version }')
        write(dir, 'c.graphql', 'mutation Find { save(title: "t") { id } }')
        write(dir, 'd.graphql', 'query Other { version }')

        when:
        def finding = operations().resolve(request('Other')).findings()[0]

        then:
        codes(operations().resolve(request('Other'))) == ['client-document-invalid']
        finding.sentence().contains('defined 3 times')
        finding.sentence().contains('a.graphql') && finding.sentence().contains('c.graphql')
        finding.documentLocation().path().endsWith('b.graphql')
    }

    void "the name member selects one operation of an inline document, and a document of several without it is ambiguous"() {
        given:
        schemaDir('books')
        def document = 'query A { version } query B { books { id } }'

        expect:
        operations().resolve(request(document, 'B')).operation().operationName() == 'B'
        codes(operations().resolve(request(document))) == ['client-operation-ambiguous']
        codes(operations().resolve(request(document, 'C'))) == ['client-operation-not-found']
        codes(operations().resolve(request('fragment F on Book { id }'))) == ['client-operation-not-found']
    }

    void "a syntax error is client-document-invalid with the line and column, inline and in a file"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'bad.graphql', 'query Bad {\n  books { id \n')
        write(dir, 'good.graphql', 'query Good { version }')

        when:
        def inline = operations().resolve(request('query {\n  books { id '))
        def named = operations().resolve(request('Good'))

        then:
        codes(inline) == ['client-document-invalid']
        inline.findings()[0].documentLocation().path() == null
        inline.findings()[0].documentLocation().line() == 2
        codes(named) == ['client-document-invalid']
        named.findings()[0].documentLocation().path() == dir.resolve('bad.graphql').toAbsolutePath().toString()
        named.findings()[0].documentLocation().line() >= 2
    }

    void "a file that does not parse is reported once, by the first request that reads the directory"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'bad.graphql', 'query Bad {')
        write(dir, 'good.graphql', 'query Good { version }')
        def operations = operations()

        expect:
        codes(operations.resolve(request('Good'))) == ['client-document-invalid']
        operations.resolve(request('Good')).operation().operationName() == 'Good'
    }

    void "a document that does not validate against the schema is client-document-invalid at the position of the node"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(request('query {\n  books {\n    titel\n  }\n}'))

        then:
        codes(outcome) == ['client-document-invalid']
        outcome.findings()[0].documentLocation().path() == null
        outcome.findings()[0].documentLocation().line() == 3
        outcome.findings()[0].documentLocation().column() == 5
    }

    void "an error of a fragment of a file names the file"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'fragments.graphql', 'fragment Titled on Book {\n  titel\n}')

        when:
        def outcome = operations().resolve(request('{ books { ...Titled } }'))

        then:
        codes(outcome) == ['client-document-invalid']
        outcome.findings()[0].documentLocation().path() == dir.resolve('fragments.graphql').toAbsolutePath().toString()
        outcome.findings()[0].documentLocation().line() == 2
    }

    void "with the checks off the document is not validated, and still assembled and described"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations(false).resolve(request('query Q($x: Int) { notInTheSchema }'))

        then:
        outcome.findings().isEmpty()
        outcome.operation().variables() == ['x']
        outcome.operation().payload() == PayloadMode.FIELD
    }

    void "with the checks off no schema is read: an inline document needs no client directory at all"() {
        given:
        def operations = new ClientOperations(new ClientDirectories([], []), false, ClientSchemaBuilder.STACK_BYTES)

        when:
        def outcome = operations.resolve(request('{ version }'))

        then:
        outcome.findings().isEmpty()
        text(outcome) == '{version}'
        operations.schemasBuilt() == 0
    }

    void "a document with an unparsable text fails also with the checks off"() {
        expect:
        codes(operations(false).resolve(request('{ version'))) == ['client-document-invalid']
    }

    void "a schema that has no directory is client-schema-missing, reported once, with the way out"() {
        given:
        schemaDir('other')
        def operations = operations()

        when:
        def first = operations.resolve(request('{ version }', '', 'books'))
        def second = operations.resolve(request('{ version }', '', 'books'))

        then:
        codes(first) == ['client-schema-missing']
        FindingRenderer.render(first.findings()[0]).contains('fix: add the directory books')
        first.operation() == null
        second.findings().isEmpty()
        second.operation() == null
    }

    void "client directories that are not configured, or do not exist, are client-schema-missing"() {
        expect:
        codes(new ClientOperations(new ClientDirectories([], []), true, 1L << 20).resolve(request('{ version }'))) == ['client-schema-missing']
        codes(new ClientOperations(new ClientDirectories([work.resolve('nothing')], []), true, 1L << 20).resolve(request('{ version }'))) == ['client-schema-missing']
    }

    void "the schema member may be empty when the client directories hold one schema, and not when they hold several"() {
        given:
        schemaDir('books')

        when:
        def one = operations().resolve(request('{ version }', '', ''))
        schemaDir('news')
        def several = operations().resolve(request('{ version }', '', ''))

        then:
        one.findings().isEmpty()
        codes(several) == ['client-schema-missing']
        FindingRenderer.render(several.findings()[0]).contains('[books, news]')
    }

    void "a directory of documents that cannot be read is client-document-invalid, not skipped"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'good.graphql', 'query Good { version }')
        def locked = Files.createDirectories(dir.resolve('locked'))
        write(locked, 'hidden.graphql', 'query Hidden { version }')
        locked.toFile().setReadable(false)
        locked.toFile().setExecutable(false)

        when:
        def outcome = operations().resolve(request('Good'))

        then: 'a user that can read the directory anyway (root, or a system without permissions) has nothing to show'
        Files.isReadable(locked) || codes(outcome).contains('client-document-invalid')

        cleanup:
        locked.toFile().setReadable(true)
        locked.toFile().setExecutable(true)
    }

    void "a client directory that is listed twice is read once"() {
        given:
        def dir = schemaDir('books')
        write(dir, 'ops/book.graphql', 'query Same { version }')
        def operations = new ClientOperations(new ClientDirectories([clients, clients.resolve('../client')], [server]), true, ClientSchemaBuilder.STACK_BYTES)

        expect:
        operations.resolve(request('Same')).operation().operationName() == 'Same'
    }

    void "a schema name that is a path is client-schema-missing, and no directory outside the client directories is read"() {
        given:
        schemaDir('books')
        def outside = Files.createDirectories(work.resolve('outside'))
        Files.writeString(outside.resolve('schema.graphqls'), SCHEMA)

        expect:
        codes(operations().resolve(request('{ version }', '', '../outside'))) == ['client-schema-missing']
        codes(operations().resolve(request('{ version }', '', outside.toString()))) == ['client-schema-missing']
        codes(operations().resolve(request('{ version }', '', 'books/../books'))) == ['client-schema-missing']
        codes(operations().resolve(request('{ version }', '', '..'))) == ['client-schema-missing']
    }

    void "the reserved schema name server reads the schema directories, and its documents are in the subdirectory server"() {
        given:
        write(server, 'schema.graphqls', SCHEMA)
        write(clients.resolve('server'), 'ops.graphql', 'query FindVersion { version }')

        when:
        def inline = operations().resolve(request('{ version }', '', 'server'))
        def named = operations().resolve(request('FindVersion', '', 'server'))

        then:
        inline.findings().isEmpty()
        named.findings().isEmpty()
        named.operation().operationName() == 'FindVersion'
    }

    void "the schema name server without schema directories is client-schema-missing"() {
        expect:
        codes(new ClientOperations(new ClientDirectories([clients], []), true, 1L << 20).resolve(request('{ version }', '', 'server'))) == ['client-schema-missing']
    }

    void "a schema directory without a schema file is client-schema-missing, and a schema that does not parse is client-schema-invalid"() {
        given:
        Files.createDirectories(clients.resolve('empty'))
        schemaDir('broken', 'type Query { a: ')
        schemaDir('dangling', 'type Query { a: Nothing }')

        expect:
        codes(operations().resolve(request('{ a }', '', 'empty'))) == ['client-schema-missing']
        codes(operations().resolve(request('{ a }', '', 'broken'))) == ['client-schema-invalid']
        codes(operations().resolve(request('{ a }', '', 'dangling'))) == ['client-schema-invalid']
    }

    void "a deprecated required input is client-schema-invalid by default, and a warning that names it when allowed"() {
        given:
        def legacy = schemaDir('legacy', 'type Query { find(name: String! @deprecated(reason: "use id")): String }\n'
                + 'input Filter { key: String! @deprecated(reason: "gone") other: String! }\n')
        def allowing = new ClientOperations(new ClientDirectories([clients], [server]), true, ClientSchemaBuilder.STACK_BYTES, true)

        when:
        def byDefault = operations().resolve(request('{ find(name: "a") }', '', 'legacy'))
        def allowed = allowing.resolve(request('{ find(name: "a") }', '', 'legacy'))
        def warnings = allowing.takeWarnings()

        then:
        codes(byDefault) == ['client-schema-invalid']
        byDefault.findings()[0].coordinate() == 'legacy'
        def file = legacy.resolve('schema.graphqls').toAbsolutePath()
        byDefault.findings()[0].sentence() == "the client schema legacy is not valid: the required input 'find.name' at ${file}:1:19 " +
                'is deprecated, and a required input cannot be deprecated; the required input \'Filter.key\' at ' +
                "${file}:2:16 is deprecated, and a required input cannot be deprecated"
        allowed.findings().isEmpty()
        warnings.size() == 2
        warnings.any { it.contains("the client schema legacy: the required input 'find.name'") }
        warnings.any { it.contains("'Filter.key'") }
        warnings.every { it.contains('client.deprecated.required.inputs=allow') }
        allowing.takeWarnings().isEmpty()
    }

    void "a deprecated required directive argument is client-schema-invalid by default, and a warning that names it when allowed"() {
        given:
        schemaDir('tagged', 'directive @tag(key: String! @deprecated(reason: "gone")) on FIELD_DEFINITION\n'
                + 'type Query { a: String @tag(key: "x") }\n')
        def allowing = new ClientOperations(new ClientDirectories([clients], [server]), true, ClientSchemaBuilder.STACK_BYTES, true)

        when:
        def byDefault = operations().resolve(request('{ a }', '', 'tagged'))
        def allowed = allowing.resolve(request('{ a }', '', 'tagged'))
        def warnings = allowing.takeWarnings()

        then:
        codes(byDefault) == ['client-schema-invalid']
        byDefault.findings()[0].sentence().contains("the required input 'tag.key' at ")
        byDefault.findings()[0].sentence().endsWith('is deprecated, and a required input cannot be deprecated')
        allowed.findings().isEmpty()
        warnings.size() == 1
        warnings[0].contains("the required input 'tag.key'")
    }

    void "the schema is built once for all the operations of a schema, and not at all without checks"() {
        given:
        schemaDir('books')
        def checked = operations()
        def unchecked = operations(false)

        when:
        (1..5).each { checked.resolve(request('{ version }')) }
        (1..5).each { unchecked.resolve(request('{ version }')) }

        then:
        checked.schemasBuilt() == 1
        checked.operations() == 5
        unchecked.schemasBuilt() == 0
    }

    void "the build of a chain of types runs on a stack of its own: a chain that overflows the default stack builds, and a stack too small is a finding"() {
        given:
        def sdl = new StringBuilder('type Query { t0: T0 }\n')
        (0..<3000).each { sdl << "type T${it} { id: ID next: ${it == 2999 ? 'String' : 'T' + (it + 1)} }\n" }
        schemaDir('chain', sdl.toString())

        when:
        def built = operations().resolve(request('{ t0 { id } }', '', 'chain'))
        def small = operations(true, 256L * 1024).resolve(request('{ t0 { id } }', '', 'chain'))

        then:
        built.findings().isEmpty()
        codes(small) == ['client-schema-invalid']
        FindingRenderer.render(small.findings()[0]).contains('fix: shorten the chain')
    }

    void "a system that gives no thread with that stack builds the schema on the calling thread"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations(true, 1L << 62).resolve(request('{ version }'))

        then:
        outcome.findings().isEmpty()
        outcome.operation() != null
    }

    void "a document over the metadata limit is client-document-too-large, and one at the limit passes"() {
        given:
        schemaDir('books')
        when:
        def aliases = { int count -> '{ ' + (0..<count).collect { "a${it}: version" }.join(' ') + ' }' }
        def small = operations(false).resolve(request(aliases.call(10)))
        def huge = operations(false).resolve(request(aliases.call(8000)))

        then:
        small.findings().isEmpty()
        codes(huge) == ['client-document-too-large']
    }

    void "the length of a string constant is counted in modified UTF-8"() {
        expect:
        ClientOperations.modifiedUtf8Length('abc') == 3
        ClientOperations.modifiedUtf8Length('é') == 2
        ClientOperations.modifiedUtf8Length('\u0000') == 2
        ClientOperations.modifiedUtf8Length('€') == 3
        ClientOperations.modifiedUtf8Length(new String(Character.toChars(0x1F600))) == 6
    }

    void "the findings render with the member as the coordinate, the document location and a fix"() {
        given:
        schemaDir('books')

        when:
        def rendered = FindingRenderer.render(operations().resolve(request('query {\n  books {\n    titel\n  }\n}')).findings()[0])

        then:
        rendered.readLines()[0].startsWith('[client-document-invalid] example.BookClient#book(): ')
        rendered.contains('\n  document inline:3:5\n')
        rendered.contains('\n  fix: correct the document at the position that the message gives')
    }

    private ClientOperations operations(List<Path> clientDirs, List<Path> serverDirs, boolean checks = true) {
        return new ClientOperations(new ClientDirectories(clientDirs, serverDirs), checks, ClientSchemaBuilder.STACK_BYTES)
    }

    void "the type name is the first selection of every abstract selection set, in the operation, an inline fragment and a fragment"() {
        given:
        schemaDir('books')

        when:
        def union = operations().resolve(request('query($t: String!) { search(term: $t) { ... on Book { title } ... on Magazine { issue } } }'))
        def named = operations().resolve(request('{ search(term: "a") { ...Hit } } fragment Hit on SearchResult { ... on Book { title } }'))
        def nested = operations().resolve(request('{ books { title } }'))

        then:
        union.findings().isEmpty()
        text(union) == text('query($t: String!) {search(term: $t) {__typename ... on Book {title} ... on Magazine {issue}}}')
        text(named) == text('{search(term: "a") {__typename ...Hit}} fragment Hit on SearchResult {__typename ... on Book {title}}')
        text(nested) == text('{books {title}}')
    }

    void "a type name that the document selects is not added again, and an alias does not count as the type name"() {
        given:
        schemaDir('books')

        when:
        def own = operations().resolve(request('{ search(term: "a") { ... on Book { title } __typename } }'))
        def aliased = operations().resolve(request('{ search(term: "a") { kind: __typename } }'))

        then:
        text(own) == text('{search(term: "a") {... on Book {title} __typename}}')
        text(aliased) == text('{search(term: "a") {__typename kind: __typename}}')
    }

    void "the type name is injected under an interface and into an inline fragment of an abstract type, and a concrete selection is left alone"() {
        given:
        schemaDir('nodes', '''
            type Query { node(id: ID!): Node nodes: [Node!]! book: Book }
            interface Node { id: ID! }
            type Book implements Node { id: ID! title: String }
        '''.stripIndent())

        when:
        def node = operations().resolve(request('{ node(id: "1") { id ... on Book { title } } }', '', 'nodes'))
        def book = operations().resolve(request('{ book { ... on Node { id } } }', '', 'nodes'))

        then:
        text(node) == text('{node(id: "1") {__typename id ... on Book {title}}}')
        text(book) == text('{book {... on Node {__typename id}}}')
    }

    void "nothing is injected with the checks off, because the types of the document are not known"() {
        given:
        schemaDir('books')

        expect:
        text(operations(false).resolve(request('{ search(term: "a") { ... on Book { title } } }'))) == text('{search(term: "a") {... on Book {title}}}')
    }

    void "an operation sent with GET must be a query, whatever the checks say"() {
        given:
        schemaDir('books', SCHEMA + 'type Subscription {\n  bookAdded: Book\n}\n')

        expect:
        codes(operations(checks).resolve(get('mutation Save($t: String!) { save(title: $t) { id } }'))) == ['client-get-mutation']
        codes(operations(checks).resolve(get('subscription { bookAdded { id } }'))) == ['client-get-mutation']
        operations(checks).resolve(get('{ version }')).findings().isEmpty()
        operations(checks).resolve(request('mutation Save($t: String!) { save(title: $t) { id } }')).findings().isEmpty()

        where:
        checks << [true, false]
    }

    private static ClientRequest get(String value) {
        return new ClientRequest('example.BookClient#book()', 'book', 'books', value, '', true)
    }

    void "a GET mutation names its member and a fix, and still reports a validation error of the same document"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(get('mutation { save(title: 1) { id } }'))

        then:
        codes(outcome).toSet() == ['client-get-mutation', 'client-document-invalid'] as Set
        FindingRenderer.render(outcome.findings().find { it.code() == 'client-get-mutation' }).contains('\n  fix: remove method = GET')
    }

    void "a GET mutation still reports its type when the client schema is missing"() {
        given:
        def unresolved = new ClientOperations(new ClientDirectories([], []), true, ClientSchemaBuilder.STACK_BYTES)

        when:
        def outcome = unresolved.resolve(get('mutation { save(title: "a") { id } }'))

        then:
        codes(outcome) == ['client-schema-missing', 'client-get-mutation']
        outcome.selectedType() == 'mutation'
    }

    void "a GET mutation still reports its type when inline fragments are duplicated"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(get('mutation { save(title: "a") { id } } '
                + 'fragment Data on Book { id } fragment Data on Book { title }'))

        then:
        codes(outcome) == ['client-document-invalid', 'client-get-mutation']
        outcome.selectedType() == 'mutation'
    }

    void "a GET mutation reports a reserved alias alongside the GET finding"() {
        given:
        schemaDir('books')

        when:
        def outcome = operations().resolve(get('mutation { save(title: "a") { id __typename: title } }'))

        then:
        codes(outcome).toSet() == ['client-get-mutation', 'client-document-invalid'] as Set
    }

    void "a retry on an interface that declares mutations names the mutations"() {
        when:
        def finding = ClientRules.retryOnMutation('example.BookClient', ['example.BookClient#save(java.lang.String)'])

        then:
        finding.code() == 'client-retry-mutation'
        FindingRenderer.render(finding).startsWith('[client-retry-mutation] example.BookClient: ')
        FindingRenderer.render(finding).contains('example.BookClient#save(java.lang.String)')
    }

    void "the documents of the schema server are read from the client directories alone when the checks are off"() {
        given:
        write(clients.resolve('server'), 'ops.graphql', 'query FindVersion { ...V } fragment V on Query { version }')

        when:
        def named = operations([clients], [], false).resolve(request('FindVersion', '', 'server'))
        def inline = operations([clients], [], false).resolve(request('{ ...V }', '', 'server'))

        then:
        named.findings().isEmpty()
        named.operation().document().contains('fragment V on Query')
        inline.findings().isEmpty()
    }

    void "the schema server needs the schema directories when the checks are on, and says how to do without them"() {
        given:
        write(clients.resolve('server'), 'ops.graphql', 'query FindVersion { version }')

        when:
        def outcome = operations([clients], [], true).resolve(request('FindVersion', '', 'server'))

        then:
        codes(outcome) == ['client-schema-missing']
        outcome.findings()[0].fix().contains('client.checks=false')
    }

    void "a client directory that does not exist is client-schema-missing for the documents of the schema server, next to one that does"() {
        given:
        write(server, 'schema.graphqls', SCHEMA)
        write(clients.resolve('server'), 'ops.graphql', 'query FindVersion { version }\nfragment Titled on Book { title }')
        Path gone = work.resolve('gone')

        when:
        def named = operations([clients, gone], [server]).resolve(request('FindVersion', '', 'server'))
        def again = operations([clients, gone], [server])
        def first = again.resolve(request('FindVersion', '', 'server'))
        def second = again.resolve(request('FindVersion', '', 'server'))
        def fragment = operations([clients, gone], [server]).resolve(request('{ book(id: "1") { ...Titled } }', '', 'server'))
        def inline = operations([clients, gone], [server]).resolve(request('{ version }', '', 'server'))

        then:
        codes(named) == ['client-schema-missing']
        named.operation() == null
        codes(first) == ['client-schema-missing']
        codes(second) == []
        second.operation() == null
        codes(fragment) == ['client-schema-missing']
        inline.findings().isEmpty()
    }

    void "no client directory at all is client-schema-missing for a named operation of the schema server, not client-operation-not-found"() {
        given:
        write(server, 'schema.graphqls', SCHEMA)

        when:
        def outcome = operations([], [server]).resolve(request('FindVersion', '', 'server'))

        then:
        codes(outcome) == ['client-schema-missing']
    }

    void "a field aliased to the type name in an abstract selection is client-document-invalid, since the injected field would share its response key"() {
        given:
        schemaDir('nodes', '''
            type Query { node(id: ID!): Node book: Book }
            interface Node { id: ID! }
            type Book implements Node { id: ID! title: String }
        '''.stripIndent())

        when:
        def same = operations().resolve(request('{ node(id: "1") { __typename: id } }', '', 'nodes'))
        def inFragment = operations().resolve(request('{ node(id: "1") { ...N } } fragment N on Node { __typename: id }', '', 'nodes'))
        def concrete = operations().resolve(request('{ node(id: "1") { id ... on Book { __typename: title } } }', '', 'nodes'))
        def object = operations().resolve(request('{ book { __typename: title } }', '', 'nodes'))

        then:
        codes(concrete) == ['client-document-invalid']
        codes(same) == ['client-document-invalid']
        same.findings()[0].documentLocation().toString() == 'inline:1:19'
        codes(inFragment) == ['client-document-invalid']
        codes(object) == ['client-document-invalid']
    }

    void "a missing client root stays fatal for every request that reads the documents of the schema server, and is reported once"() {
        given:
        write(server, 'schema.graphqls', SCHEMA)
        write(clients.resolve('server'), 'ops.graphql', 'fragment Titled on Book { title }')
        def shared = operations([clients, work.resolve('gone')], [server])

        when:
        def first = shared.resolve(request('{ book(id: "1") { ...Titled } }', '', 'server'))
        def second = shared.resolve(request('{ book(id: "2") { ...Titled } }', '', 'server'))

        then:
        codes(first) == ['client-schema-missing']
        first.operation() == null
        second.operation() == null
        codes(second) == []
    }

    void "the finding of a missing document root names the method that reads the documents, not the one that resolved the layout"() {
        given:
        write(server, 'schema.graphqls', SCHEMA)
        write(clients.resolve('server'), 'ops.graphql', 'query FindVersion { version }')
        def shared = operations([clients, work.resolve('gone')], [server])

        when:
        def inline = shared.resolve(new ClientRequest('example.BookClient#plain()', 'plain', 'server', '{ version }', ''))
        def named = shared.resolve(new ClientRequest('example.BookClient#named()', 'named', 'server', 'FindVersion', ''))

        then:
        inline.findings().isEmpty()
        named.findings()[0].coordinate() == 'example.BookClient#named()'
    }

    void "a request that fails after its operation was selected still knows the type of the operation"() {
        given:
        schemaDir('books')

        when:
        def failed = operations().resolve(get('mutation { save(title: 1) { id } }'))
        def missing = operations().resolve(request('FindNothing'))

        then:
        failed.operation() == null
        failed.selectedType() == 'mutation'
        missing.selectedType() == null
    }
}
