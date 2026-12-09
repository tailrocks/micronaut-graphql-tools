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
import example.generated.model.Review;
import example.generated.resolver.BookResolver;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

import java.util.List;

/** Test-only advised replacement of a generated type resolver. */
@Singleton
@Replaces(BookResolvers.BookFields.class)
@Requires(property = "test.generated-bindings.advised-resolver", value = "true")
class AdvisedBookFields implements BookResolver {

    private final Library library;

    AdvisedBookFields(Library library) {
        this.library = library;
    }

    @Override
    @GeneratedResolverAdvice
    public String summary(Book source) {
        return source.title() + " (" + source.year() + ") by " + source.author().name();
    }

    @Override
    public List<Review> reviews(Book source, Integer first) {
        List<Review> all = library.reviews(source.id());
        return first == null ? all : all.stream().limit(first).toList();
    }
}
