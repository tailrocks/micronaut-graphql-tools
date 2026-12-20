package com.example.resolver;

import com.example.model.Book;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookQueryResolver extends QueryResolver {
    /**
     * Finds a book.
     */
    @Nullable Book book(String id, @Nullable String language);
}
