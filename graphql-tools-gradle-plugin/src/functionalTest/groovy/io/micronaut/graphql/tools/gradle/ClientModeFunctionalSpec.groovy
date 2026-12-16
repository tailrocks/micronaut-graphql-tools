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
package io.micronaut.graphql.tools.gradle

import org.gradle.testkit.runner.TaskOutcome

import java.nio.file.Files

/**
 * Client mode of the generation task: the split schema, the include and exclude rules, operation roots outside the module, the output
 * that does not depend on the order of files and roots, the one diagnostic for two operations of one name, and the up-to-date, build
 * cache and configuration cache behavior with an edit of one document.
 */
class ClientModeFunctionalSpec extends ClientProjectsFunctionalSpec {

    private static final String PACKAGE = 'example/library/model'
    private static final List<String> OPERATION_CLASSES = ['GetBook', 'ListBooks', 'AddBook', 'AuthorWithBooks', 'AllAuthors']

    private String spec(String extra = '') {
        """
            codegen {
                mode = Mode.CLIENT
                packageName = "example.library"
                schemaDirs.from("src/main/graphql/schema")
                client {
                    operations {
                        dirs.from("src/main/graphql/operations", "../shared")
                    }
                }
                $extra
            }
        """.stripIndent()
    }

    private void canonicalProject(String extra = '') {
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/operations', OPERATIONS)
        filesOutside('shared', SHARED_OPERATIONS)
        write('build.gradle.kts', generationBuild(spec(extra)))
    }

    private List<String> generatedClasses() {
        snapshot(sourcesOf('main')).keySet().findAll { it.startsWith(PACKAGE + '/') }.collect {
            it.substring(PACKAGE.length() + 1, it.length() - '.java'.length())
        }
    }

    def "split schema files and operation roots outside the module generate one package on Gradle #gradle"() {
        given:
        canonicalProject()

        when:
        def result = build(gradle, 'generateGraphQL')
        def sources = snapshot(sourcesOf('main'))

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        OPERATION_CLASSES.every { generatedClasses().containsAll([it, it + 'Variables']) }
        // a field of a type extension in another file, and the enum and the input of the schema files
        sources["$PACKAGE/AuthorWithBooksAuthor.java".toString()].contains('books')
        generatedClasses().containsAll(['Genre', 'BookInput'])
        sources.keySet().findAll { it.endsWith('.java') && !it.endsWith('package-info.java') }
                .every { sources[it].startsWith('package example.library.model;') || sources[it].contains('\npackage example.library.model;') }
        sources.keySet().findAll { it.endsWith('.java') }.every { it.startsWith('example/library/') }

        where:
        gradle << GRADLE_VERSIONS
    }

    def "include and exclude rules select the schema files and the operation documents on Gradle #gradle"() {
        given:
        canonicalProject('''
                includes = listOf("**/*.graphqls")
                excludes = listOf("**/internal/**")
                client {
                    operations {
                        includes = listOf("**/*.graphql")
                        excludes = listOf("**/drafts/**", "**/*.wip.graphql")
                    }
                }
        ''')
        // in no selection: a second Book that would clash, a draft that selects a field the schema does not have, work in progress
        write('src/main/graphql/schema/internal/Legacy.graphqls', 'type Book {\n  legacy: Boolean\n}\n')
        write('src/main/graphql/operations/drafts/Broken.graphql', 'query Broken { book(id: "1") { nope } }\n')
        write('src/main/graphql/operations/Next.wip.graphql', 'query Next { nope }\n')
        write('src/main/graphql/operations/README.md', 'Not GraphQL\n')

        when:
        def result = build(gradle, 'generateGraphQL')

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        generatedClasses().containsAll(OPERATION_CLASSES)
        !generatedClasses().any { it.startsWith('Broken') || it.startsWith('Next') }

        when: 'the exclude of the drafts is removed, the draft is an operation and its error fails the build'
        write('build.gradle.kts', generationBuild(spec('''
                excludes = listOf("**/internal/**")
                client {
                    operations {
                        excludes = listOf("**/*.wip.graphql")
                    }
                }
        ''')))
        def failed = buildAndFail(gradle, 'generateGraphQL')

        then:
        failed.output.contains('[operation-invalid]')
        failed.output.contains('nope')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a file of an operation root outside the module is an input, and the cache key does not hold its location on Gradle #gradle"() {
        given:
        canonicalProject()
        assert outcome(build(gradle, 'generateGraphQL'), ':generateGraphQL') == TaskOutcome.SUCCESS
        assert outcome(build(gradle, 'generateGraphQL'), ':generateGraphQL') == TaskOutcome.UP_TO_DATE

        when: 'a document of the outside root changes'
        writeOutside('shared/AllAuthors.graphql', 'query AllAuthors { authors { id name books { id } } }\n')
        def changed = build(gradle, 'generateGraphQL')

        then:
        outcome(changed, ':generateGraphQL') == TaskOutcome.SUCCESS
        snapshot(sourcesOf('main'))["$PACKAGE/AllAuthorsAuthors.java".toString()].contains('books')

        when: 'the outside root is moved and the build file points to the new place'
        Files.createDirectories(outside('elsewhere'))
        Files.move(outside('shared'), outside('elsewhere/moved'))
        write('build.gradle.kts', generationBuild(spec().replace('"../shared"', '"../elsewhere/moved"')))
        def moved = build(gradle, 'generateGraphQL')

        then:
        outcome(moved, ':generateGraphQL') == TaskOutcome.UP_TO_DATE

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the output is the same for any order of files, roots and schema files on Gradle #gradle"() {
        given:
        canonicalProject()
        def first = build(gradle, 'generateGraphQL')
        def expected = snapshot(sourcesOf('main')) + snapshot(resourcesOf('main'))

        when: 'every operation is in one file of one root, the roots are listed the other way round, and the schema is one file in another order'
        project.resolve('src/main/graphql').toFile().deleteDir()
        outside('shared').toFile().deleteDir()
        writeOutside('shared/everything.graphql', (SHARED_OPERATIONS + OPERATIONS).values().join('\n'))
        write('src/main/graphql/schema/only.graphqls', SCHEMA_FILES.keySet().toList().reverse().collect { SCHEMA_FILES[it] }.join('\n'))
        write('src/main/graphql/operations/placeholder.md', 'No document here\n')
        write('build.gradle.kts', generationBuild(spec().replace('"src/main/graphql/operations", "../shared"',
                '"../shared", "src/main/graphql/operations"')))
        def second = build(gradle, 'generateGraphQL')

        then:
        outcome(first, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(second, ':generateGraphQL') == TaskOutcome.SUCCESS
        !expected.isEmpty()
        snapshot(sourcesOf('main')) + snapshot(resourcesOf('main')) == expected

        when: 'the documents are spread over many files whose names sort the other way round'
        project.resolve('src/main/graphql').toFile().deleteDir()
        outside('shared').toFile().deleteDir()
        (SHARED_OPERATIONS + OPERATIONS).values().eachWithIndex { text, i -> write("src/main/graphql/operations/z${9 - i}/doc${9 - i}.graphql", text) }
        SCHEMA_FILES.values().eachWithIndex { text, i -> write("src/main/graphql/schema/z${9 - i}.graphqls", text) }
        Files.createDirectories(outside('shared'))
        write('build.gradle.kts', generationBuild(spec()))
        def third = build(gradle, 'generateGraphQL')

        then:
        outcome(third, ':generateGraphQL') == TaskOutcome.SUCCESS
        snapshot(sourcesOf('main')) + snapshot(resourcesOf('main')) == expected

        where:
        gradle << GRADLE_VERSIONS
    }

    def "two operations of one name in two roots fail with one diagnostic that names both files, #name, on Gradle #gradle"() {
        given:
        canonicalProject()
        write('src/main/graphql/operations/Books.graphql', first)
        writeOutside('shared/Books.graphql', second)

        when:
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('The GraphQL code generator reported 1 error(s):')
        result.output.contains("[duplicate-operation] The operation 'Books' is defined twice:")
        result.output.contains('src/main/graphql/operations/Books.graphql:1:')
        result.output.contains('../shared/Books.graphql:1:')
        !exists(sourcesOf('main') + '/' + PACKAGE + '/Books.java')

        where:
        [name, first, second, gradle] << [
                [['identical documents', 'query Books { books { title } }', 'query Books { books { title } }'],
                 ['different selections', 'query Books { books { title } }', 'query Books { books { id author { name } } }'],
                 ['different arguments', 'query Books($n: Int) { books(limit: $n) { title } }', 'query Books { books { title } }'],
                 ['different argument types', 'query Books($n: Int) { books(limit: $n) { title } }', 'query Books($n: Int!) { books(limit: $n) { title } }']],
                GRADLE_VERSIONS].combinations().collect { it.flatten() }
    }

    def "an unchanged build is up to date, a clean build comes from the cache, and the configuration cache is reused on Gradle #gradle"() {
        given:
        canonicalProject()

        when:
        def first = build(gradle, 'generateGraphQL')
        def second = build(gradle, 'generateGraphQL')
        def expected = snapshot(sourcesOf('main')) + snapshot(resourcesOf('main'))
        build(gradle, 'clean')
        def restored = build(gradle, 'generateGraphQL')

        then:
        outcome(first, ':generateGraphQL') == TaskOutcome.SUCCESS
        outcome(second, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        outcome(restored, ':generateGraphQL') == TaskOutcome.FROM_CACHE
        !expected.isEmpty()
        snapshot(sourcesOf('main')) + snapshot(resourcesOf('main')) == expected

        when: 'the configuration cache stores the build, reuses it, and a changed document runs the task on the reused entry'
        build(gradle, 'clean')
        def stored = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        def reused = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)
        writeOutside('shared/AllAuthors.graphql', 'query AllAuthors { authors { name } }\n')
        def edited = build(gradle, 'generateGraphQL', CONFIGURATION_CACHE)

        then:
        stored.output.contains('Configuration cache entry stored')
        outcome(stored, ':generateGraphQL') == TaskOutcome.FROM_CACHE
        !cacheProblems(stored)
        reused.output.contains('Reusing configuration cache')
        outcome(reused, ':generateGraphQL') == TaskOutcome.UP_TO_DATE
        !cacheProblems(reused)
        edited.output.contains('Reusing configuration cache')
        outcome(edited, ':generateGraphQL') == TaskOutcome.SUCCESS
        !cacheProblems(edited)

        where:
        gradle << GRADLE_VERSIONS
    }

    def "a change to one document regenerates only the files of its operation on Gradle #gradle"() {
        given:
        canonicalProject()
        build(gradle, 'generateGraphQL')
        def before = snapshot(sourcesOf('main'))

        when:
        write('src/main/graphql/operations/ListBooks.graphql',
                'query ListBooks($genre: Genre, $limit: Int) { books(genre: $genre, limit: $limit) { id title genre } }\n')
        def result = build(gradle, 'generateGraphQL')
        def after = snapshot(sourcesOf('main'))
        def changed = (before.keySet() + after.keySet()).findAll { before[it] != after[it] }

        then:
        outcome(result, ':generateGraphQL') == TaskOutcome.SUCCESS
        !changed.isEmpty()
        changed.every { it.startsWith("$PACKAGE/ListBooks".toString()) }
        after.keySet() == before.keySet()

        where:
        gradle << GRADLE_VERSIONS
    }

    def "an operation directory that is configured but empty is not the same input as none on Gradle #gradle"() {
        given:
        settings()
        files('src/main/graphql/schema', SCHEMA_FILES)
        files('src/main/graphql/schema', OPERATIONS)
        Files.createDirectories(project.resolve('src/main/graphql/empty'))
        def configure = { String operationDirs ->
            write('build.gradle.kts', generationBuild("""
                codegen {
                    mode = Mode.CLIENT
                    packageName = "example.library"
                    schemaDirs.from("src/main/graphql/schema")
                    $operationDirs
                }
            """.stripIndent()))
        }
        configure('')
        assert outcome(build(gradle, 'generateGraphQL'), ':generateGraphQL') == TaskOutcome.SUCCESS

        when: 'the documents of the schema directory are no longer read, because an empty directory is the only operation directory'
        configure('client { operations { dirs.from("src/main/graphql/empty") } }')
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('[no-operation-documents]')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "an operation directory that does not exist fails the task even when the other inputs are unchanged on Gradle #gradle"() {
        given:
        canonicalProject()
        assert outcome(build(gradle, 'generateGraphQL'), ':generateGraphQL') == TaskOutcome.SUCCESS

        when:
        write('build.gradle.kts', generationBuild(spec('client { operations { dirs.from("src/main/graphql/gone") } }')))
        def result = buildAndFail(gradle, 'generateGraphQL')

        then:
        result.output.contains('[operation-file-unreadable]')
        result.output.contains('gone')

        where:
        gradle << GRADLE_VERSIONS
    }
}
