package com.example.resolver;

import com.example.model.Book;
import com.example.model.Review;
import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookResolver extends TypeResolver<Book> {
    List<DataFetcherResult<Review>> reviews(Book source, @Nullable Integer first);

    @Nullable List<DataFetcherResult<@Nullable String>> editors(Book source, @Nullable Integer first);

    @Nullable Integer rating(Book source, int scale);
}
