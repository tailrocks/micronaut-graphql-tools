package com.example.resolver;

import com.example.model.Book;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.List;
import java.util.concurrent.CompletionStage;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.books.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BooksQueryResolver extends QueryResolver {
    CompletionStage<List<DataFetcherResult<Book>>> books(@Nullable Integer first, DataFetchingEnvironment environment) throws Exception;
}
