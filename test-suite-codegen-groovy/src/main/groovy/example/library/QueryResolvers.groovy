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
package example.library

import example.generated.model.Book
import example.generated.model.BookFilter
import example.generated.model.Citation
import example.generated.model.Node
import example.generated.model.Entry
import example.generated.model.Labelled
import example.generated.model.Note
import example.generated.model.SearchResult
import example.generated.model.Shelf
import example.generated.resolver.BookQueryResolver
import example.generated.resolver.BooksQueryResolver
import example.generated.resolver.CitationsQueryResolver
import example.generated.resolver.ClassValueQueryResolver
import example.generated.resolver.NodeQueryResolver
import example.generated.resolver.EntriesQueryResolver
import example.generated.resolver.TagsQueryResolver
import example.generated.resolver.NotesQueryResolver
import example.generated.resolver.SearchQueryResolver
import example.generated.resolver.ShelfQueryResolver
import example.generated.resolver.StartedQueryResolver
import groovy.transform.CompileStatic
import io.micronaut.core.annotation.Nullable
import jakarta.inject.Singleton

import java.time.Instant

// Each class only implements a generated contract: no annotation, dictionary or schema-specific glue
@CompileStatic
class QueryResolvers {

    private QueryResolvers() {
    }

    @Singleton
    static class BookQuery implements BookQueryResolver {
        private final Library library

        BookQuery(Library library) {
            this.library = library
        }

        @Override
        @Nullable Book book(String id) {
            library.book(id)
        }
    }

    @Singleton
    static class BooksQuery implements BooksQueryResolver {
        private final Library library

        BooksQuery(Library library) {
            this.library = library
        }

        @Override
        List<Book> books(@Nullable BookFilter filter) {
            library.books().findAll { Book book ->
                filter == null ||
                        (filter.title.asOptional().map { String title -> book.title.contains(title) }.orElse(true) &&
                                filter.genre.asOptional().map { genre -> book.genre == genre }.orElse(true) &&
                                filter.minYear.asOptional().map { Integer year -> book.year >= year }.orElse(true))
            }
        }
    }

    @Singleton
    static class NodeQuery implements NodeQueryResolver {
        private final Library library

        NodeQuery(Library library) {
            this.library = library
        }

        @Override
        @Nullable Node node(String id) {
            Node found = library.book(id)
            if (found == null) {
                found = library.author(id)
            }
            if (found == null) {
                found = library.allReviews().find { it.id == id }
            }
            found
        }
    }

    @Singleton
    static class SearchQuery implements SearchQueryResolver {
        private final Library library

        SearchQuery(Library library) {
            this.library = library
        }

        @Override
        List<SearchResult> search(String text) {
            List<SearchResult> found = []
            found.addAll(library.books().findAll { it.title.contains(text) })
            found.addAll(library.authors().findAll { it.name.contains(text) })
            found
        }
    }

    @Singleton
    static class CitationsQuery implements CitationsQueryResolver {
        private final Library library

        CitationsQuery(Library library) {
            this.library = library
        }

        @Override
        List<Citation> citations() {
            List<Citation> found = []
            found.addAll(library.books())
            found.addAll(library.allReviews())
            found
        }
    }

    @Singleton
    static class TagsQuery implements TagsQueryResolver {

        @Override
        List<Labelled> tags() {
            [new TagEntity('t1', 'first'), new TagEntity('t2', 'second')] as List<Labelled>
        }
    }

    @Singleton
    static class EntriesQuery implements EntriesQueryResolver {

        @Override
        List<Entry> entries() {
            [new EntryEntity('e1', 'Dune', 412), new EntryEntity('e2', 'Emma', 474)] as List<Entry>
        }
    }

    @Singleton
    static class NotesQuery implements NotesQueryResolver {

        @Override
        List<Note> notes() {
            [new NoteEntity('n1', 'first'), new NoteEntity('n2', 'second')] as List<Note>
        }
    }

    @Singleton
    static class ClassValueQuery implements ClassValueQueryResolver {

        @Override
        String classValue() {
            'keyword'
        }
    }

    @Singleton
    static class StartedQuery implements StartedQueryResolver {

        @Override
        Instant started() {
            Library.STARTED
        }
    }

    @Singleton
    static class ShelfQuery implements ShelfQueryResolver {

        @Override
        @Nullable Shelf shelf(String id) {
            id == 's1' ? new Shelf('s1', true, 'Atlas') : null
        }
    }
}
