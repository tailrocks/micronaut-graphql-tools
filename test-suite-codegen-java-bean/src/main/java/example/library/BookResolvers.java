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

import example.generated.model.Book;
import example.generated.model.BookInput;
import example.generated.model.BookPatch;
import example.generated.model.Review;
import example.generated.resolver.BookReviewsResolver;
import example.generated.resolver.BookSummaryResolver;
import example.generated.resolver.MutationContract;
import example.generated.resolver.SubscriptionContract;
import io.micronaut.core.annotation.Nullable;
import jakarta.inject.Singleton;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.util.List;

public final class BookResolvers {

    private BookResolvers() {
    }

    @Singleton
    public record BookSummary() implements BookSummaryResolver {
        @Override
        public String summary(Book source) {
            return source.getTitle() + " (" + source.getYear() + ") by " + source.getAuthor().getName();
        }
    }

    @Singleton
    public record BookReviews(Library library) implements BookReviewsResolver {
        @Override
        public List<Review> reviews(Book source, @Nullable Integer first) {
            List<Review> all = library.reviews(source.getId());
            return first == null ? all : all.stream().limit(first).toList();
        }
    }

    @Singleton
    public static final class Subscriptions implements SubscriptionContract {
        private final Sinks.Many<Book> sink = Sinks.many().multicast().directBestEffort();

        void publish(Book book) {
            sink.tryEmitNext(book);
        }

        @Override
        public Publisher<Book> bookAdded() {
            return sink.asFlux();
        }
    }

    @Singleton
    public record Mutations(Library library, Subscriptions added) implements MutationContract {
        @Override
        public Book addBook(BookInput input) {
            Book book = library.add(Library.book("b" + (library.books().size() + 1), input.getTitle(), input.getSubtitle().orElse(null),
                    input.getGenre(), library.author(input.getAuthorId()).orElseThrow(), input.getYear()));
            added.publish(book);
            return book;
        }

        @Override
        public @Nullable Book patchBook(String id, BookPatch patch) {
            return library.book(id).map(book -> library.replace(Library.book(book.getId(),
                    patch.getTitle().orElse(book.getTitle()),
                    patch.getSubtitle().isOmitted() ? book.getSubtitle() : patch.getSubtitle().getValue(),
                    book.getGenre(), book.getAuthor(), patch.getYear().orElse(book.getYear())))).orElse(null);
        }
    }
}
