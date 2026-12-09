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
import example.generated.resolver.BookQueryResolver;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Nullable;
import jakarta.inject.Singleton;

/** Test-only replacement of a generated-contract resolver. */
@Singleton
@Replaces(QueryResolvers.BookQuery.class)
@Requires(property = "test.generated-bindings.replaced-resolver", value = "true")
final class ReplacementBookQuery implements BookQueryResolver {

    private final Library library;

    ReplacementBookQuery(Library library) {
        this.library = library;
    }

    @Override
    public @Nullable Book book(String id) {
        return library.book(id).map(book -> new Book(book.id(), "replacement", book.subtitle(), book.genre(), book.author(),
                book.year())).orElse(null);
    }
}
