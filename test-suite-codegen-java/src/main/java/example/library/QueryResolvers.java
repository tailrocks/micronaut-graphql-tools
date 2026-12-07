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
package example.library;

import example.generated.model.Author;
import example.generated.model.Book;
import example.generated.model.Citation;
import example.generated.model.Node;
import example.generated.model.Entry;
import example.generated.model.Labelled;
import example.generated.model.Note;
import example.generated.model.SearchResult;
import example.generated.model.Shelf;
import example.generated.model.BookFilter;
import example.generated.resolver.BookQueryResolver;
import example.generated.resolver.BooksQueryResolver;
import example.generated.resolver.CitationsQueryResolver;
import example.generated.resolver.ClassValueQueryResolver;
import example.generated.resolver.NodeQueryResolver;
import example.generated.resolver.EntriesQueryResolver;
import example.generated.resolver.TagsQueryResolver;
import example.generated.resolver.NotesQueryResolver;
import example.generated.resolver.SearchQueryResolver;
import example.generated.resolver.ShelfQueryResolver;
import example.generated.resolver.StartedQueryResolver;
import io.micronaut.core.annotation.Nullable;
import jakarta.inject.Singleton;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// Each class only implements a generated contract: no annotation, dictionary or schema-specific glue
public final class QueryResolvers {

    private QueryResolvers() {
    }

    @Singleton
    public record BookQuery(Library library) implements BookQueryResolver {
        @Override
        public @Nullable Book book(String id) {
            return library.book(id).orElse(null);
        }
    }

    @Singleton
    public record BooksQuery(Library library) implements BooksQueryResolver {
        @Override
        public List<Book> books(@Nullable BookFilter filter) {
            return library.books().stream()
                    .filter(book -> filter == null || filter.title().asOptional().map(book.title()::contains).orElse(true))
                    .filter(book -> filter == null || filter.genre().asOptional().map(genre -> book.genre() == genre).orElse(true))
                    .filter(book -> filter == null || filter.minYear().asOptional().map(year -> book.year() >= year).orElse(true))
                    .toList();
        }
    }

    @Singleton
    public record NodeQuery(Library library) implements NodeQueryResolver {
        @Override
        public @Nullable Node node(String id) {
            Node book = library.book(id).orElse(null);
            if (book != null) {
                return book;
            }
            return library.author(id).<Node>map(author -> author).orElseGet(() ->
                    library.allReviews().stream().filter(review -> review.id().equals(id)).findFirst().orElse(null));
        }
    }

    @Singleton
    public record SearchQuery(Library library) implements SearchQueryResolver {
        @Override
        public List<SearchResult> search(String text) {
            List<SearchResult> found = new ArrayList<>();
            library.books().stream().filter(book -> book.title().contains(text)).forEach(found::add);
            library.authors().stream().filter(author -> author.name().contains(text)).forEach(found::add);
            return found;
        }
    }

    @Singleton
    public record CitationsQuery(Library library) implements CitationsQueryResolver {
        @Override
        public List<Citation> citations() {
            List<Citation> found = new ArrayList<>(library.books());
            found.addAll(library.allReviews());
            return found;
        }
    }

    @Singleton
    public record TagsQuery() implements TagsQueryResolver {
        @Override
        public List<Labelled> tags() {
            return List.of(new TagEntity("t1", "first"), new TagEntity("t2", "second"));
        }
    }

    @Singleton
    public record EntriesQuery() implements EntriesQueryResolver {
        @Override
        public List<Entry> entries() {
            return List.of(new EntryEntity("e1", "Dune", 412), new EntryEntity("e2", "Emma", 474));
        }
    }

    @Singleton
    public record NotesQuery() implements NotesQueryResolver {
        @Override
        public List<Note> notes() {
            return List.of(new NoteEntity("n1", "first"), new NoteEntity("n2", "second"));
        }
    }

    @Singleton
    public record StartedQuery() implements StartedQueryResolver {
        @Override
        public Instant started() {
            return Library.STARTED;
        }
    }

    @Singleton
    public record ClassValueQuery() implements ClassValueQueryResolver {
        @Override
        public String classValue() {
            return "keyword";
        }
    }

    @Singleton
    public record ShelfQuery() implements ShelfQueryResolver {
        @Override
        public @Nullable Shelf shelf(String id) {
            return "s1".equals(id) ? new Shelf("s1", true, "Atlas") : null;
        }
    }
}
