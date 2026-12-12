package com.example.resolver;

import com.example.model.Book;
import com.example.model.BookFilter;
import graphql.schema.DataFetchingEnvironment;
import groovy.transform.CompileStatic;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.List;
import javax.annotation.processing.Generated;

/**
 * The resolver contract of the field Query.books.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@CompileStatic
public interface BooksQueryResolver extends QueryResolver {
    List<Book> books(@Nullable BookFilter filter, DataFetchingEnvironment environment);
}
