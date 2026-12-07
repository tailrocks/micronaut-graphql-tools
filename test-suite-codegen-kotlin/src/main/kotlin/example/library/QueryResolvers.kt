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
import example.generated.resolver.NodeQueryResolver
import example.generated.resolver.EntriesQueryResolver
import example.generated.resolver.TagsQueryResolver
import example.generated.resolver.NotesQueryResolver
import example.generated.resolver.SearchQueryResolver
import example.generated.resolver.ShelfQueryResolver
import example.generated.resolver.StartedQueryResolver
import jakarta.inject.Singleton
import java.time.Instant

// Each class only implements a generated contract: no annotation, dictionary or schema-specific glue

@Singleton
class BookQuery(private val library: Library) : BookQueryResolver {
    override suspend fun book(id: String): Book? = library.book(id)
}

@Singleton
class BooksQuery(private val library: Library) : BooksQueryResolver {
    override suspend fun books(filter: BookFilter?): List<Book> = library.books()
        .filter { book -> filter == null || filter.title.asOptional().map { book.title.contains(it) }.orElse(true) }
        .filter { book -> filter == null || filter.genre.asOptional().map { book.genre == it }.orElse(true) }
        .filter { book -> filter == null || filter.minYear.asOptional().map { book.year >= it }.orElse(true) }
}

@Singleton
class NodeQuery(private val library: Library) : NodeQueryResolver {
    override suspend fun node(id: String): Node? =
        library.book(id) ?: library.author(id) ?: library.allReviews().firstOrNull { it.id == id }
}

@Singleton
class SearchQuery(private val library: Library) : SearchQueryResolver {
    override suspend fun search(text: String): List<SearchResult> =
        library.books().filter { it.title.contains(text) } + library.authors().filter { it.name.contains(text) }
}

@Singleton
class CitationsQuery(private val library: Library) : CitationsQueryResolver {
    override suspend fun citations(): List<Citation> = library.books() + library.allReviews()
}

@Singleton
class TagsQuery : TagsQueryResolver {
    override suspend fun tags(): List<Labelled> = listOf(TagEntity("t1", "first"), TagEntity("t2", "second"))
}

@Singleton
class EntriesQuery : EntriesQueryResolver {
    override suspend fun entries(): List<Entry> = listOf(EntryEntity("e1", "Dune", 412), EntryEntity("e2", "Emma", 474))
}

@Singleton
class NotesQuery : NotesQueryResolver {
    override suspend fun notes(): List<Note> = listOf(NoteEntity("n1", "first"), NoteEntity("n2", "second"))
}

@Singleton
class StartedQuery : StartedQueryResolver {
    override suspend fun started(): Instant = Library.STARTED
}

@Singleton
class ShelfQuery : ShelfQueryResolver {
    override suspend fun shelf(id: String): Shelf? = if (id == "s1") Shelf("s1", true, "Atlas") else null
}
