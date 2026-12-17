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

import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.stream.Collectors

/**
 * The shared fixtures of the client mode scenarios: a library schema split over several files, operation documents in a root of the
 * project and in a root beside it, and helpers that read the generated sources. The Gradle project is the directory {@code app} of a
 * workspace, so that a directory beside the project is a root outside the module.
 */
abstract class ClientProjectsFunctionalSpec extends PluginFunctionalSpec {


    static final Map<String, String> SCHEMA_FILES = [
            'query.graphqls'     : '''type Query {
  book(id: ID!): Book
  books(genre: Genre, limit: Int): [Book!]!
  author(id: ID!): Author
}

type Mutation {
  addBook(input: BookInput!): Book!
}
''',
            'book.graphqls'      : '''type Book {
  id: ID!
  title: String!
  genre: Genre
  author: Author!
}

enum Genre {
  FANTASY
  HORROR
  MYSTERY
}

input BookInput {
  title: String!
  authorId: ID!
  genre: Genre
}
''',
            'author.graphqls'    : '''type Author {
  id: ID!
  name: String!
}
''',
            'extensions.graphqls': '''extend type Author {
  books: [Book!]!
}

extend type Query {
  authors: [Author!]!
}
''']

    static final Map<String, String> OPERATIONS = [
            'GetBook.graphql'  : 'query GetBook($id: ID!) { book(id: $id) { id title genre author { name } } }\n',
            'ListBooks.graphql': 'query ListBooks($genre: Genre, $limit: Int) { books(genre: $genre, limit: $limit) { id title } }\n',
            'AddBook.graphql'  : 'mutation AddBook($input: BookInput!) { addBook(input: $input) { id title } }\n']

    static final Map<String, String> SHARED_OPERATIONS = [
            'AuthorWithBooks.graphql': 'query AuthorWithBooks($id: ID!) { author(id: $id) { name books { title } } }\n',
            'AllAuthors.graphql'     : 'query AllAuthors { authors { id name } }\n']

    @TempDir
    Path workspace

    def setup() {
        project = workspace.resolve('app')
        Files.createDirectories(project)
    }

    protected Path outside(String path) {
        workspace.resolve(path)
    }

    protected void writeOutside(String path, String text) {
        def file = outside(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    protected void files(String directory, Map<String, String> files) {
        files.each { name, text -> write("$directory/$name", text) }
    }

    protected void filesOutside(String directory, Map<String, String> files) {
        files.each { name, text -> writeOutside("$directory/$name", text) }
    }

    protected static String quoted(String... paths) {
        paths.collect { '"' + it + '"' }.join(', ')
    }

    /** The build file of a project that generates only: no runtime dependency is resolved. */
    protected String generationBuild(String specs) {
        kotlinBuild(specs)
    }

    protected static String sourcesOf(String spec) {
        "build/generated/sources/graphqlTools/$spec"
    }

    protected static String resourcesOf(String spec) {
        "build/generated/resources/graphqlTools/$spec"
    }

    /** The files below a directory of the project by relative path, with their text. */
    protected Map<String, String> snapshot(String directory) {
        Path root = project.resolve(directory)
        if (!Files.isDirectory(root)) {
            return [:]
        }
        Files.walk(root).withCloseable { paths ->
            paths.filter { Files.isRegularFile(it) }.collect(Collectors.toList())
        }.collectEntries { [(root.relativize(it).toString().replace('\\', '/')): Files.readString(it)] }.sort()
    }
}
