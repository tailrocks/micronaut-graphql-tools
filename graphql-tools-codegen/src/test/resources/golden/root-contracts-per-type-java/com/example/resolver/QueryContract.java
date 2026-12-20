package com.example.resolver;

import com.example.model.Book;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the root type Query.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface QueryContract extends QueryResolver {
    /**
     * Finds a book.
     */
    @Nullable Book book(String id, @Nullable String language);

    List<Book> books(int first, @Nullable String after, @Nullable List<String> ids, @Nullable List<@Nullable String> tags);

    int version();

    @Nullable Double ratio(@Nullable Double scale, boolean strict);
}
