package com.example.resolver;

import com.example.model.Book;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import javax.annotation.processing.Generated;
import org.dataloader.DataLoader;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookQueryResolver extends QueryResolver {
    @Nullable Book book(String id, DataLoader<String, Book> bookLoader, DataFetchingEnvironment environment);
}
