package com.example.resolver;

import com.example.model.Book;
import com.example.model.Review;
import io.micronaut.graphql.tools.resolver.TypeResolver;
import java.util.List;
import java.util.concurrent.CompletionStage;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The resolver contract of the type Book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public interface BookResolver extends TypeResolver<Book> {
    CompletionStage<List<Review>> reviews(Book source, @Nullable Integer first);

    CompletionStage<@Nullable List<@Nullable String>> editors(Book source, @Nullable Integer first);

    CompletionStage<@Nullable Integer> rating(Book source, int scale);
}
