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
import example.generated.resolver.QueryContract;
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
    public record Queries(Library library) implements QueryContract {
        @Override
        public @Nullable Book book(String id) {
            return library.book(id).orElse(null);
        }

        @Override
        public List<Book> books(@Nullable BookFilter filter) {
            return library.books().stream()
                    .filter(book -> filter == null || filter.getTitle().asOptional().map(book.getTitle()::contains).orElse(true))
                    .filter(book -> filter == null || filter.getGenre().asOptional().map(genre -> book.getGenre() == genre).orElse(true))
                    .filter(book -> filter == null || filter.getFromYear().asOptional().map(year -> book.getYear() >= year).orElse(true))
                    .toList();
        }

        @Override
        public @Nullable Node node(String id) {
            Node book = library.book(id).orElse(null);
            if (book != null) {
                return book;
            }
            return library.author(id).<Node>map(author -> author).orElseGet(() ->
                    library.allReviews().stream().filter(review -> review.getId().equals(id)).findFirst().orElse(null));
        }

        @Override
        public List<SearchResult> search(String text) {
            List<SearchResult> found = new ArrayList<>();
            library.books().stream().filter(book -> book.getTitle().contains(text)).forEach(found::add);
            library.authors().stream().filter(author -> author.getName().contains(text)).forEach(found::add);
            return found;
        }

        @Override
        public List<Citation> citations() {
            List<Citation> found = new ArrayList<>(library.books());
            found.addAll(library.allReviews());
            return found;
        }

        @Override
        public List<Entry> entries() {
            return List.of(new EntryEntity("e1", "Dune", 412), new EntryEntity("e2", "Emma", 474));
        }

        @Override
        public List<Labelled> tags() {
            return List.of(new TagEntity("t1", "first"), new TagEntity("t2", "second"));
        }

        @Override
        public List<Note> notes() {
            return List.of(new NoteEntity("n1", "first"), new NoteEntity("n2", "second"));
        }

        @Override
        public Instant started() {
            return Library.STARTED;
        }

        @Override
        public String classValue() {
            return "keyword";
        }

        @Override
        public @Nullable Shelf shelf(String id) {
            if (!"s1".equals(id)) {
                return null;
            }
            Shelf shelf = new Shelf();
            shelf.setId("s1");
            shelf.setIsOpen(true);
            shelf.setLabel("Atlas");
            return shelf;
        }
    }
}
