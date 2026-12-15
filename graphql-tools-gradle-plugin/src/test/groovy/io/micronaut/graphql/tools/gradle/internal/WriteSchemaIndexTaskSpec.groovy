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
package io.micronaut.graphql.tools.gradle.internal

import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class WriteSchemaIndexTaskSpec extends Specification {

    private static final String HEADER = '# GraphQL schema files, one classpath path per line\n'

    @TempDir
    Path directory

    private WriteSchemaIndexTask task(Map<String, String> directories) {
        def project = ProjectBuilder.builder().withProjectDir(directory.toFile()).build()
        def task = project.tasks.create('index', WriteSchemaIndexTask)
        task.projectDirectory.set(directory.toFile())
        task.directories.set(directories)
        task.outputDirectory.set(directory.resolve('out').toFile())
        task
    }

    private Path file(String path, String text = 'type Query { a: Int }') {
        def file = directory.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
        file
    }

    private String index() {
        Files.readString(directory.resolve('out/META-INF/micronaut-graphql-tools/schema-index.txt'))
    }

    def "the index lists the graphqls files with the prefix of their resource root, sorted"() {
        given:
        file('res/graphql/b.graphqls')
        file('res/graphql/a/c.graphqls')
        file('res/graphql/a/ops.graphql')
        file('res/graphql/readme.txt')

        when:
        task('res/graphql': 'graphql').write()

        then:
        index() == HEADER + 'graphql/a/c.graphqls\ngraphql/b.graphqls\n'
    }

    def "a directory that is a resource root has no prefix, and several directories merge"() {
        given:
        file('res/x.graphqls')
        file('more/schemas/y.graphqls')

        when:
        task('res': '', 'more/schemas': 'schemas').write()

        then:
        index() == HEADER + 'schemas/y.graphqls\nx.graphqls\n'
    }

    def "no schema file writes no index and removes the previous one"() {
        given:
        file('out/META-INF/micronaut-graphql-tools/schema-index.txt', 'stale')
        file('out/leftover.txt', 'stale')
        Files.createDirectories(directory.resolve('res/graphql'))

        when:
        task('res/graphql': 'graphql', 'missing': 'missing').write()

        then:
        !Files.exists(directory.resolve('out/META-INF/micronaut-graphql-tools/schema-index.txt'))
        !Files.exists(directory.resolve('out/leftover.txt'))
    }
}
