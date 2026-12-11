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
import example.generated.model.Genre;
import example.generated.model.Review;
import jakarta.inject.Singleton;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Singleton
public class Library {

    public static final Instant STARTED = Instant.parse("2024-01-02T03:04:05Z");

    private final Map<String, Author> authors = new ConcurrentHashMap<>();
    private final List<Book> books = new CopyOnWriteArrayList<>();
    private final Map<String, List<Review>> reviews = new ConcurrentHashMap<>();

    public Library() {
        Author ada = author("a1", "Ada", Instant.parse("1815-12-10T00:00:00Z"));
        Author carl = author("a2", "Carl", null);
        authors.put(ada.getId(), ada);
        authors.put(carl.getId(), carl);
        books.add(book("b1", "Engines", "A history", Genre.HISTORY, ada, 1843));
        books.add(book("b2", "Cosmos", null, Genre.SCIENCE, carl, 1980));
        reviews.put("b1", List.of(review("r1", 5, "Superb"), review("r2", 3, null), review("r3", 4, "Solid")));
    }

    private static Author author(String id, String name, Instant born) {
        Author author = new Author();
        author.setId(id);
        author.setName(name);
        author.setBorn(born);
        return author;
    }

    static Book book(String id, String title, String subtitle, Genre genre, Author author, int year) {
        // the all-args constructor of beanConstructor ALL_ARGS, in the order of the fields of the schema; the author below uses the setters
        return new Book(id, title, subtitle, genre, author, year);
    }

    private static Review review(String id, int stars, String text) {
        Review review = new Review();
        review.setId(id);
        review.setStars(stars);
        review.setText(text);
        return review;
    }

    public List<Book> books() {
        return List.copyOf(books);
    }

    public Optional<Book> book(String id) {
        return books.stream().filter(book -> book.getId().equals(id)).findFirst();
    }

    public Optional<Author> author(String id) {
        return Optional.ofNullable(authors.get(id));
    }

    public List<Author> authors() {
        return List.copyOf(authors.values());
    }

    public List<Review> reviews(String bookId) {
        return reviews.getOrDefault(bookId, List.of());
    }

    public List<Review> allReviews() {
        List<Review> all = new ArrayList<>();
        reviews.values().forEach(all::addAll);
        return all;
    }

    public Book add(Book book) {
        books.add(book);
        return book;
    }

    public Book replace(Book book) {
        books.replaceAll(existing -> existing.getId().equals(book.getId()) ? book : existing);
        return book;
    }
}
