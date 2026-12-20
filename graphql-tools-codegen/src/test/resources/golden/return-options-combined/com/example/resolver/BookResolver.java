package com.example.resolver;

import com.example.model.Book;
import com.example.model.Review;
import graphql.execution.DataFetcherResult;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookResolver extends TypeResolver<Book> {
    CompletionStage<DataFetcherResult<List<Review>>> reviews(Book source, @Nullable Integer first, DataFetchingEnvironment environment) throws
            Exception;

    CompletionStage<Optional<List<@Nullable String>>> editors(Book source, @Nullable Integer first, DataFetchingEnvironment environment) throws
            Exception;

    CompletionStage<Optional<Integer>> rating(Book source, int scale, DataFetchingEnvironment environment) throws Exception;
}
