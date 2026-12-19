package com.example.resolver;

import com.example.model.Book;
import graphql.schema.DataFetchingEnvironment;
import io.micronaut.graphql.tools.resolver.QueryResolver;
import java.util.concurrent.CompletionStage;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the field Query.book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookQueryResolver extends QueryResolver {
    CompletionStage<@Nullable Book> book(String id, DataFetchingEnvironment environment) throws Exception;
}
