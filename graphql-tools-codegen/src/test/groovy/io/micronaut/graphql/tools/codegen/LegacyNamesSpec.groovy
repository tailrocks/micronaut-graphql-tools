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
import io.micronaut.graphql.tools.codegen.schema.LegacyNames
import spock.lang.IgnoreIf
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The nested result type names of the legacy client style (#967): singularised key names, per-operation counters in document order, and
 * the types of the type conditions. The differential tests run the legacy generator on the same documents and need it on the class path
 * ({@code codegen.legacy.classpath}); the golden snapshots of the names do not.
 */
class LegacyNamesSpec extends Specification {

    @TempDir Path dir

    static final Path FIXTURE = Paths.get(LegacyNamesSpec.getResource('/schema/client-legacy-names').toURI())

    // the types that the shapes of #961 and #966 own: the builder and the response mappers of the legacy classes, the variables and the fragments
    static final Set<String> SHAPES = ['Builder', 'Mapper', 'Variables', 'Fragments'] as Set

    // the requests that only the golden snapshot covers: a named fragment on an object type, spread beside an inline condition on an
    // interface, is a member of its own here, so that its fields and its accessor are kept, where the legacy generator holds it in
    // the shared fragments class of the abstract type; likewise an object type that two conditions on abstract types name, which keeps the fields of
    // both conditions in a member of its own
    static final Set<String> GOLDEN_ONLY = ['NamedSpreadQuery', 'NamedAbstractQuery', 'OverlapQuery', 'ItemNodeQuery'] as Set

    @Shared Map<String, List<String>> generated
    @Shared List<GeneratedFile> files

    def setupSpec() {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY).build())
                .withSchemaDirectory(FIXTURE).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        files = result.files()
        generated = new TreeMap<>()
        result.files().findAll { it.path().matches('com/example/model/\\w+(Query|Mutation|Subscription)\\.java') }.each { file ->
            generated[file.path().substring(file.path().lastIndexOf('/') + 1) - '.java'] = nestedTypes(file.content())
        }
    }

    @IgnoreIf({ !LegacyOracle.available() })
    def "the nested type names of every operation are the names of the legacy generator"() {
        given:
        def documents = Files.list(FIXTURE.resolve('ops')).sorted().toList()
        def legacy = LegacyOracle.nestedNames(FIXTURE.resolve('schema.graphqls'), documents)

        expect:
        generated.keySet() == legacy.keySet()
        generated.findAll { request, names -> !GOLDEN_ONLY.contains(request) }.every { request, names ->
            names.sort(false) == (legacy[request] - request).findAll { !SHAPES.contains(it) }.sort(false)
        }
    }

    @IgnoreIf({ !LegacyOracle.available() })
    def "the singular of a key is the singular of the legacy generator"() {
        given:
        def words = WORDS + WORDS*.capitalize()

        expect:
        LegacyOracle.singularize(words).every { word, singular -> LegacyNames.singularize(word) == singular }
    }

    def "the golden snapshot of the names holds without the legacy generator"() {
        expect:
        new GoldenFiles().assertMatches('legacy-names', [new GeneratedFile('names.txt', generated.collect { request, names ->
            "$request: ${names.join(', ')}\n"
        }.join(''))])
    }

    def "a member that groups object types keeps the fields of the enclosing interface and of every condition"() {
        given:
        def source = files.find { it.path().endsWith('model/OverlapQuery.java') }.content()

        expect:
        // the field owner of the interface is a record below the member of the union, and not a string
        !(source =~ /String owner/)
        // an object type that two conditions name is a member of its own with the fields of both conditions
        source =~ /(?s)record AsAuthor\([^)]*String id[^)]*String name/
    }

    def "an object type with a mapping for a field of its own keeps a member of its own"() {
        when:
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY)
                        .typeMappings(['Author.id': 'java.util.UUID']).build())
                .withSchemaDirectory(FIXTURE).build().generate()
        def source = result.files().find { it.path().endsWith('model/EdgesQuery.java') }.content()

        then:
        source =~ /(?s)record AsAuthor\([^)]*UUID id/
    }

    def "a condition inside a condition and a condition on the enclosing type are kept by the members"() {
        expect:
        // the field id of ... on Node inside ... on Item is read by the member of the object type that implements both
        files.find { it.path().endsWith('model/ItemNodeQuery.java') }.content() =~ /(?s)record AsTool\([^)]*id/
        // the field id of ... on Node is read by the member of the union too
        files.find { it.path().endsWith('model/NodeUnionQuery.java') }.content() =~ /(?s)record AsSearchResult\([^)]*id/
    }

    def "the generated sources of the corpus compile"() {
        when:
        def compiled = ClientCompilation.plain(Files.createTempDirectory(dir, 'legacy-names'), files)

        then:
        compiled.success
    }

    def "a key is singularised for a list only, and capitalised"() {
        expect:
        LegacyNames.typeName(key, list) == name

        where:
        key         | list  || name
        'books'     | true  || 'Book'
        'books'     | false || 'Books'
        'coAuthors' | true  || 'CoAuthor'
        'addresses' | true  || 'Address'
        'statuses'  | true  || 'Status'
        'shelves'   | true  || 'Shelf'
        'people'    | true  || 'Person'
        'data'      | true  || 'Data'
        'series'    | true  || 'Series'
        '_private'  | true  || '_Private'
        'first'     | false || 'First'
        's'         | true  || 'S'
        's'         | false || 'S'
    }

    def "the names do not depend on other operations or on the order of the documents"() {
        given:
        def work = Files.createTempDirectory(dir, 'legacy-names')
        Files.writeString(work.resolve('schema.graphqls'), Files.readString(FIXTURE.resolve('schema.graphqls')))
        def only = Files.createDirectories(work.resolve('ops')).resolve('only.graphql')
        Files.writeString(only, Files.readString(FIXTURE.resolve('ops/aliases.graphql')))

        when:
        def alone = names(work)
        Files.writeString(work.resolve('ops/a.graphql'), 'query Added { books { title author { name } } authors { name } }')
        Files.writeString(work.resolve('ops/z.graphql'), Files.readString(FIXTURE.resolve('ops/lists.graphql')))
        def withOthers = names(work)

        then:
        alone.keySet() == ['AliasedQuery', 'CollideQuery', 'AddAuthoredMutation'] as Set
        alone.every { request, names -> withOthers[request] == names }
        withOthers.keySet().containsAll(['AddedQuery', 'ListsQuery'])
    }

    // the legacy generator fails on such a key, so it has no differential case: the name falls back to the capitalised key and the counter applies
    def "a list key that singularises to nothing is named after the capitalised key, and the counter applies"() {
        given:
        def work = Files.createTempDirectory(dir, 'legacy-names')
        Files.writeString(work.resolve('schema.graphqls'), Files.readString(FIXTURE.resolve('schema.graphqls')))
        Files.writeString(Files.createDirectories(work.resolve('ops')).resolve('empty.graphql'),
                'query Empty { s: authors { name s: books { title } } }')

        expect:
        names(work)['EmptyQuery'] == ['Data', 'S', 'S1']
    }

    private static Map<String, List<String>> names(Path directory) {
        def result = GraphQLCodeGenerator.builder().withOutputDirectory(Paths.get('build/unused'))
                .withOptions(Options.builder().mode(Mode.CLIENT).packageName('com.example').clientStyle(ClientStyle.APOLLO_LEGACY).build())
                .withSchemaDirectory(directory).build().generate()
        assert result.diagnostics().findAll { it.severity() == Diagnostic.Severity.ERROR }.isEmpty()
        result.files().findAll { it.path().matches('com/example/model/\\w+(Query|Mutation|Subscription)\\.java') }
                .collectEntries { [(it.path().substring(it.path().lastIndexOf('/') + 1) - '.java'): nestedTypes(it.content())] }
    }

    // the types that a request class declares, in the order of the source
    private static List<String> nestedTypes(String source) {
        def found = []
        def matcher = source =~ /(?m)^    (?:public |static |final |sealed |abstract )*(?:record|interface|class) (\w+)/
        while (matcher.find()) {
            found << matcher.group(1)
        }
        found.findAll { !SHAPES.contains(it) }
    }

    static final List<String> WORDS = ['book', 'books', 'author', 'authors', 'address', 'addresses', 'status', 'statuses', 'category', 'categories',
                                       'person', 'people', 'child', 'children', 'man', 'men', 'knife', 'knives', 'shelf', 'shelves', 'wolf', 'wolves',
                                       'life', 'lives', 'box', 'boxes', 'church', 'churches', 'bus', 'buses', 'hero', 'heroes', 'photo', 'photos',
                                       'day', 'days', 'story', 'stories', 'movie', 'movies', 'series', 'species', 'data', 'media', 'criteria',
                                       'analysis', 'analyses', 'index', 'indices', 'vertex', 'vertices', 'matrix', 'matrices', 'quiz', 'quizzes',
                                       'mouse', 'mice', 'louse', 'lice', 'ox', 'axis', 'axes', 'crisis', 'crises', 'test', 'tests', 'archive',
                                       'archives', 'tive', 'objectives', 'database', 'databases', 'edition', 'editions', 'message', 'messages',
                                       'recipient', 'recipients', 'class', 'classes', 'glass', 'news', 'sheep', 'fish', 'money', 'information',
                                       'equipment', 'police', 'jeans', 'goose', 'geese', 'zombie', 'zombies', 'move', 'moves', 'sex', 'sexes',
                                       'item', 'items', 'node', 'nodes', 'edge', 'edges', 'search', 'results', 'result', 'alias', 'aliases',
                                       'shoe', 'shoes', 'octopus', 'viri', 'virus', 'tomato', 'tomatoes', 'x', 's', 'ss', 'sis', 'us', 'is']
}
