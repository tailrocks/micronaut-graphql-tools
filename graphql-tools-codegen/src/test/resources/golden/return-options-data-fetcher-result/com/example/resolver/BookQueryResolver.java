package com.example.resolver;

import com.example.model.Book;
import graphql.execution.DataFetcherResult;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookQueryResolver extends QueryResolver {
    DataFetcherResult<@Nullable Book> book(String id);
}
